package com.example.music

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ActiveMediaSession(
    val packageName: String,
    val appName: String,
    val appIcon: Drawable?,
    val title: String,
    val artist: String,
    val album: String,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val albumArt: Bitmap?
)

data class ExternalNowPlaying(
    val packageName: String,
    val appName: String,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val albumArt: Bitmap?,
    val appIcon: Drawable?
)

data class KnownMusicApp(
    val packageName: String,
    val label: String,
    val isInstalled: Boolean,
    val icon: Drawable?
)

/**
 * Observes and controls external installed music players via Android MediaSessionManager,
 * relying on NotificationListener access to MediaListenerService without capturing headset buttons.
 */
class MediaControllerHub(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sessionManager =
        context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val listenerComponent = ComponentName(context, MediaListenerService::class.java)

    private val _hasNotificationAccess = MutableStateFlow(checkNotificationAccess())
    val hasNotificationAccess: StateFlow<Boolean> = _hasNotificationAccess.asStateFlow()

    private val _sessions = MutableStateFlow<List<ActiveMediaSession>>(emptyList())
    val sessions: StateFlow<List<ActiveMediaSession>> = _sessions.asStateFlow()

    private val _selectedPackage = MutableStateFlow<String?>(null)
    val selectedPackage: StateFlow<String?> = _selectedPackage.asStateFlow()

    private val _nowPlaying = MutableStateFlow<ExternalNowPlaying?>(null)
    val nowPlaying: StateFlow<ExternalNowPlaying?> = _nowPlaying.asStateFlow()

    private val _knownApps = MutableStateFlow<List<KnownMusicApp>>(discoverKnownMusicApps())
    val knownApps: StateFlow<List<KnownMusicApp>> = _knownApps.asStateFlow()

    private val _streamVolumePercent = MutableStateFlow(readStreamVolumePercent())
    val streamVolumePercent: StateFlow<Int> = _streamVolumePercent.asStateFlow()

    private var controllers: List<MediaController> = emptyList()
    private val callbacks = mutableMapOf<MediaController, MediaController.Callback>()
    private var activeListenerRegistered = false

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { newControllers ->
            updateControllers(newControllers.orEmpty())
        }

    init {
        refreshSessions()
        scope.launch {
            while (isActive) {
                delay(1_000L)
                val selected = findActiveController()
                if (selected?.playbackState?.state == PlaybackState.STATE_PLAYING) {
                    rebuildStateFromControllers()
                }
            }
        }
    }

    fun checkNotificationAccess(): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return enabled.contains(listenerComponent.flattenToString()) ||
            enabled.contains(context.packageName)
    }

    fun openNotificationAccessSettings(hostContext: Context) {
        val detailIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
                putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    listenerComponent.flattenToString()
                )
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        val opened = runCatching {
            hostContext.startActivity(detailIntent)
            true
        }.getOrDefault(false)

        if (!opened) {
            val fallback = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { hostContext.startActivity(fallback) }
        }
    }

    fun refreshSessions() {
        val granted = checkNotificationAccess()
        _hasNotificationAccess.value = granted
        _knownApps.value = discoverKnownMusicApps()
        _streamVolumePercent.value = readStreamVolumePercent()

        if (!granted) {
            clearCallbacks()
            controllers = emptyList()
            _sessions.value = emptyList()
            _nowPlaying.value = null
            return
        }

        if (!activeListenerRegistered) {
            runCatching {
                sessionManager.addOnActiveSessionsChangedListener(
                    sessionsChangedListener,
                    listenerComponent
                )
                activeListenerRegistered = true
            }
        }

        val active = runCatching {
            sessionManager.getActiveSessions(listenerComponent)
        }.getOrDefault(emptyList())
        updateControllers(active)
    }

    fun selectSession(packageName: String) {
        _selectedPackage.value = packageName
        rebuildStateFromControllers()
    }

    fun playPause() {
        val controller = findActiveController() ?: return
        val state = controller.playbackState?.state
        if (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING) {
            controller.transportControls.pause()
        } else {
            controller.transportControls.play()
        }
    }

    fun skipNext() {
        findActiveController()?.transportControls?.skipToNext()
    }

    fun skipPrevious() {
        findActiveController()?.transportControls?.skipToPrevious()
    }

    fun seekTo(positionMs: Long) {
        findActiveController()?.transportControls?.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun adjustMusicVolume(stepDelta: Int) {
        val direction = if (stepDelta >= 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        repeat(kotlin.math.abs(stepDelta).coerceAtLeast(1)) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        }
        _streamVolumePercent.value = readStreamVolumePercent()
    }

    fun openOrInstallApp(hostContext: Context, packageName: String) {
        val pm = hostContext.packageManager
        val launch = pm.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (launch != null) {
            runCatching { hostContext.startActivity(launch) }
            return
        }
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching {
            hostContext.startActivity(market)
            true
        }.getOrDefault(false)
        if (!opened) {
            val web = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=$packageName")
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            runCatching { hostContext.startActivity(web) }
        }
    }

    private fun updateControllers(newList: List<MediaController>) {
        // Filter out RideMode itself so the External Apps tab controls 3P players cleanly
        val externalOnly = newList.filter { it.packageName != context.packageName }
        clearCallbacks()
        controllers = externalOnly
        externalOnly.forEach { ctrl ->
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    rebuildStateFromControllers()
                }

                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    rebuildStateFromControllers()
                }

                override fun onSessionDestroyed() {
                    refreshSessions()
                }
            }
            callbacks[ctrl] = cb
            ctrl.registerCallback(cb)
        }
        rebuildStateFromControllers()
    }

    private fun clearCallbacks() {
        callbacks.forEach { (ctrl, cb) ->
            runCatching { ctrl.unregisterCallback(cb) }
        }
        callbacks.clear()
    }

    private fun findActiveController(): MediaController? {
        val targetPkg = _selectedPackage.value
        return controllers.firstOrNull { it.packageName == targetPkg }
            ?: controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: controllers.firstOrNull()
    }

    private fun rebuildStateFromControllers() {
        val pm = context.packageManager
        val mapped = controllers.map { ctrl ->
            val pkg = ctrl.packageName
            val meta = ctrl.metadata
            val pb = ctrl.playbackState
            val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?: "Ready to Play"
            val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }
                ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: loadAppLabel(pm, pkg)
            val album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
            val art = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            val durationMs = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
            val positionMs = pb?.position?.coerceAtLeast(0L) ?: 0L
            val isPlaying = pb?.state == PlaybackState.STATE_PLAYING || pb?.state == PlaybackState.STATE_BUFFERING

            ActiveMediaSession(
                packageName = pkg,
                appName = loadAppLabel(pm, pkg),
                appIcon = loadAppIcon(pm, pkg),
                title = title,
                artist = artist,
                album = album,
                isPlaying = isPlaying,
                positionMs = positionMs,
                durationMs = durationMs,
                albumArt = art
            )
        }
        _sessions.value = mapped

        val currentPkg = _selectedPackage.value
        val activeSession = mapped.firstOrNull { it.packageName == currentPkg }
            ?: mapped.firstOrNull { it.isPlaying }
            ?: mapped.firstOrNull()

        if (activeSession != null && _selectedPackage.value != activeSession.packageName) {
            _selectedPackage.value = activeSession.packageName
        }

        _nowPlaying.value = activeSession?.let {
            ExternalNowPlaying(
                packageName = it.packageName,
                appName = it.appName,
                title = it.title,
                artist = it.artist,
                isPlaying = it.isPlaying,
                positionMs = it.positionMs,
                durationMs = it.durationMs,
                albumArt = it.albumArt,
                appIcon = it.appIcon
            )
        }
    }

    private fun readStreamVolumePercent(): Int {
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        return ((cur * 100f) / maxVol).toInt().coerceIn(0, 100)
    }

    private fun discoverKnownMusicApps(): List<KnownMusicApp> {
        val pm = context.packageManager
        return KNOWN_MUSIC_PACKAGES.map { (pkg, defaultLabel) ->
            val installed = isPackageInstalled(pm, pkg)
            KnownMusicApp(
                packageName = pkg,
                label = if (installed) loadAppLabel(pm, pkg) else defaultLabel,
                isInstalled = installed,
                icon = if (installed) loadAppIcon(pm, pkg) else null
            )
        }
    }

    private fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }
            true
        }.getOrDefault(false)
    }

    private fun loadAppLabel(pm: PackageManager, pkg: String): String {
        return KNOWN_MUSIC_PACKAGES.firstOrNull { it.first == pkg }?.second
            ?: runCatching {
                val ai = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(ai).toString()
            }.getOrDefault(pkg)
    }

    private fun loadAppIcon(pm: PackageManager, pkg: String): Drawable? {
        return runCatching { pm.getApplicationIcon(pkg) }.getOrNull()
    }

    fun release() {
        clearCallbacks()
        if (activeListenerRegistered) {
            runCatching { sessionManager.removeOnActiveSessionsChangedListener(sessionsChangedListener) }
            activeListenerRegistered = false
        }
    }

    companion object {
        val KNOWN_MUSIC_PACKAGES = listOf(
            "com.google.android.apps.youtube.music" to "YouTube Music",
            "com.spotify.music" to "Spotify",
            "com.google.android.youtube" to "YouTube",
            "com.amazon.mp3" to "Amazon Music",
            "com.jio.media.jiobeats" to "JioSaavn",
            "com.gaana" to "Gaana",
            "com.bsbportal.music" to "Wynk Music"
        )
    }
}
