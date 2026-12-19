package com.example.music

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import androidx.media.session.MediaButtonReceiver
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class HelmetMediaEvent(
    val actionLabel: String,
    val detail: String,
    val timestampMs: Long = System.currentTimeMillis()
)

object HelmetMediaEventBus {
    private val _events = MutableStateFlow<HelmetMediaEvent?>(null)
    val events: StateFlow<HelmetMediaEvent?> = _events.asStateFlow()

    fun emit(actionLabel: String, detail: String = "") {
        _events.value = HelmetMediaEvent(
            actionLabel = actionLabel,
            detail = detail
        )
    }

    fun clear() {
        _events.value = null
    }
}

/**
 * Integrates [MediaSessionCompat] and [MediaButtonReceiver] with the app's Media3 [Player]
 * so Bluetooth/wired motorcycle helmet communication hardware buttons (e.g. Sena, Cardo)
 * reliably control Play, Pause, Skip Next, Skip Previous, and Seek even while riding with
 * the screen locked or RideMode backgrounded.
 */
class HelmetMediaSessionBridge(
    context: Context,
    private val player: Player,
    sessionActivityIntent: PendingIntent? = null,
    private val onPlayWithEmptyQueue: () -> Unit = {},
    private val onHardwareCommand: (HelmetMediaEvent) -> Unit = {
        HelmetMediaEventBus.emit(it.actionLabel, it.detail)
    }
) {

    private val appContext = context.applicationContext
    private var released = false

    @Volatile
    var lastPublishedMetadata: MediaMetadataCompat? = null
        private set

    @Volatile
    var lastPublishedPlaybackState: PlaybackStateCompat? = null
        private set

    private val mediaButtonReceiverComponent = ComponentName(
        appContext,
        MediaButtonReceiver::class.java
    )

    private val mediaButtonPendingIntent: PendingIntent = PendingIntent.getBroadcast(
        appContext,
        REQUEST_CODE_MEDIA_BUTTON,
        Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            component = mediaButtonReceiverComponent
        },
        pendingIntentImmutableFlags()
    )

    private val sessionCallback = Callback()

    val mediaSessionCompat: MediaSessionCompat = MediaSessionCompat(
        appContext,
        SESSION_TAG,
        mediaButtonReceiverComponent,
        mediaButtonPendingIntent
    ).apply {
        @Suppress("DEPRECATION")
        setFlags(
            MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
        )
        sessionActivityIntent?.let { setSessionActivity(it) }
        setMediaButtonReceiver(mediaButtonPendingIntent)
        setCallback(sessionCallback)
        isActive = true
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                // Re-assert MediaSessionCompat priority when audio starts so AVRCP helmet buttons stay bound.
                mediaSessionCompat.isActive = true
            }
            syncPlaybackState()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncPlaybackState()
        }

        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
            syncMetadata()
            syncPlaybackState()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncMetadata()
            syncPlaybackState()
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            syncPlaybackState()
        }
    }

    init {
        player.addListener(playerListener)
        syncMetadata()
        syncPlaybackState()
    }

    fun setActive(active: Boolean) {
        if (!released) {
            mediaSessionCompat.isActive = active
        }
    }

    /**
     * Routes an incoming [Intent.ACTION_MEDIA_BUTTON] intent (from [MediaButtonReceiver] or
     * foreground hardware key forwarding) directly to [mediaSessionCompat]'s callback.
     */
    fun handleIntent(intent: Intent?): Boolean {
        if (released || intent == null) return false
        if (sessionCallback.onMediaButtonEvent(intent)) {
            return true
        }
        return MediaButtonReceiver.handleIntent(mediaSessionCompat, intent) != null
    }

    fun dispatchKeyEvent(keyEvent: KeyEvent): Boolean {
        if (released) return false
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, keyEvent)
        }
        return sessionCallback.onMediaButtonEvent(intent) ||
            mediaSessionCompat.controller.dispatchMediaButtonEvent(keyEvent)
    }

    fun syncMetadata() {
        if (released) return
        val item = player.currentMediaItem
        val meta = player.mediaMetadata
        val title = meta.title?.toString()?.takeIf { it.isNotBlank() }
            ?: item?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
            ?: if (player.mediaItemCount == 0) "No Track Loaded" else "Unknown Track"
        val artist = meta.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: item?.mediaMetadata?.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: "RideMode Audio"
        val album = meta.albumTitle?.toString()
            ?: item?.mediaMetadata?.albumTitle?.toString()
            ?: ""
        val artUri = (meta.artworkUri ?: item?.mediaMetadata?.artworkUri)?.toString()
        val duration = player.duration.coerceAtLeast(0L)

        val compatMeta = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, album)
            .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, artist)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration)
            .apply {
                if (!artUri.isNullOrBlank()) {
                    putString(MediaMetadataCompat.METADATA_KEY_ART_URI, artUri)
                }
            }
            .build()
        lastPublishedMetadata = compatMeta
        mediaSessionCompat.setMetadata(compatMeta)
    }

    fun syncPlaybackState() {
        if (released) return
        val compatState = when {
            player.playbackState == Player.STATE_BUFFERING -> PlaybackStateCompat.STATE_BUFFERING
            player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_READY) ->
                PlaybackStateCompat.STATE_PLAYING
            player.mediaItemCount > 0 -> PlaybackStateCompat.STATE_PAUSED
            else -> PlaybackStateCompat.STATE_STOPPED
        }
        val speed = if (compatState == PlaybackStateCompat.STATE_PLAYING) 1.0f else 0.0f
        val state = PlaybackStateCompat.Builder()
            .setActions(SUPPORTED_ACTIONS)
            .setState(compatState, player.currentPosition.coerceAtLeast(0L), speed)
            .build()
        lastPublishedPlaybackState = state
        mediaSessionCompat.setPlaybackState(state)
    }

    private fun currentTrackTitle(): String {
        return player.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() }
            ?: player.currentMediaItem?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
            ?: ""
    }

    private fun handleMediaButtonIntent(mediaButtonEvent: Intent): Boolean {
        if (mediaButtonEvent.action != Intent.ACTION_MEDIA_BUTTON) return false
        val keyEvent = IntentCompat.getParcelableExtra(
            mediaButtonEvent,
            Intent.EXTRA_KEY_EVENT,
            KeyEvent::class.java
        ) ?: return false

        val isSupportedKey = when (keyEvent.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_STOP,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            KeyEvent.KEYCODE_MEDIA_REWIND -> true
            else -> false
        }
        if (!isSupportedKey) return false

        if (keyEvent.action == KeyEvent.ACTION_DOWN && keyEvent.repeatCount == 0) {
            when (keyEvent.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY -> invokePlay()
                KeyEvent.KEYCODE_MEDIA_PAUSE -> invokePause()
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_HEADSETHOOK -> {
                    if (player.isPlaying) invokePause() else invokePlay()
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> invokeSkipNext()
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> invokeSkipPrevious()
                KeyEvent.KEYCODE_MEDIA_STOP -> invokeStop()
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> invokeFastForward()
                KeyEvent.KEYCODE_MEDIA_REWIND -> invokeRewind()
            }
        }
        return true
    }

    private fun invokePlay() {
        if (player.mediaItemCount == 0) {
            onHardwareCommand(HelmetMediaEvent("HELMET PLAY", "Loading library"))
            onPlayWithEmptyQueue()
            return
        }
        if (player.playbackState == Player.STATE_IDLE) {
            player.prepare()
        }
        player.play()
        syncPlaybackState()
        onHardwareCommand(HelmetMediaEvent("HELMET PLAY", currentTrackTitle()))
    }

    private fun invokePause() {
        player.pause()
        syncPlaybackState()
        onHardwareCommand(HelmetMediaEvent("HELMET PAUSE", currentTrackTitle()))
    }

    private fun invokeStop() {
        player.pause()
        player.seekTo(0L)
        syncPlaybackState()
        onHardwareCommand(HelmetMediaEvent("HELMET STOP", currentTrackTitle()))
    }

    private fun invokeSkipNext() {
        if (player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
        } else if (player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT)) {
            player.seekToNext()
        }
        syncMetadata()
        syncPlaybackState()
        onHardwareCommand(HelmetMediaEvent("HELMET NEXT", currentTrackTitle()))
    }

    private fun invokeSkipPrevious() {
        val actionLabel = if (player.currentPosition > RESTART_THRESHOLD_MS) {
            player.seekTo(0L)
            "HELMET RESTART"
        } else if (player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
            "HELMET PREV"
        } else if (player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS)) {
            player.seekToPrevious()
            "HELMET PREV"
        } else {
            player.seekTo(0L)
            "HELMET PREV"
        }
        syncMetadata()
        syncPlaybackState()
        onHardwareCommand(HelmetMediaEvent(actionLabel, currentTrackTitle()))
    }

    private fun invokeFastForward() {
        val dur = player.duration
        val target = if (dur > 0L) (player.currentPosition + SEEK_STEP_MS).coerceAtMost(dur)
        else player.currentPosition + SEEK_STEP_MS
        player.seekTo(target)
        syncPlaybackState()
        onHardwareCommand(HelmetMediaEvent("HELMET +15S", currentTrackTitle()))
    }

    private fun invokeRewind() {
        val target = (player.currentPosition - SEEK_STEP_MS).coerceAtLeast(0L)
        player.seekTo(target)
        syncPlaybackState()
        onHardwareCommand(HelmetMediaEvent("HELMET -15S", currentTrackTitle()))
    }

    private inner class Callback : MediaSessionCompat.Callback() {
        override fun onMediaButtonEvent(mediaButtonEvent: Intent): Boolean {
            return handleMediaButtonIntent(mediaButtonEvent) || super.onMediaButtonEvent(mediaButtonEvent)
        }

        override fun onPlay() = invokePlay()
        override fun onPause() = invokePause()
        override fun onStop() = invokeStop()
        override fun onSkipToNext() = invokeSkipNext()
        override fun onSkipToPrevious() = invokeSkipPrevious()
        override fun onFastForward() = invokeFastForward()
        override fun onRewind() = invokeRewind()
        override fun onSeekTo(pos: Long) {
            player.seekTo(pos.coerceAtLeast(0L))
            syncPlaybackState()
        }
    }

    fun release() {
        if (released) return
        released = true
        player.removeListener(playerListener)
        mediaSessionCompat.isActive = false
        mediaSessionCompat.release()
    }

    companion object {
        private const val SESSION_TAG = "RideModeHelmetMediaSession"
        private const val REQUEST_CODE_MEDIA_BUTTON = 4108
        private const val RESTART_THRESHOLD_MS = 3_000L
        private const val SEEK_STEP_MS = 15_000L

        const val SUPPORTED_ACTIONS: Long =
            PlaybackStateCompat.ACTION_PLAY or
                PlaybackStateCompat.ACTION_PAUSE or
                PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                PlaybackStateCompat.ACTION_SEEK_TO or
                PlaybackStateCompat.ACTION_STOP or
                PlaybackStateCompat.ACTION_FAST_FORWARD or
                PlaybackStateCompat.ACTION_REWIND

        fun isHardwareMediaKeyCode(keyCode: Int): Boolean {
            return when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_HEADSETHOOK,
                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                KeyEvent.KEYCODE_MEDIA_STOP,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_MEDIA_REWIND -> true
                else -> false
            }
        }

        private fun pendingIntentImmutableFlags(): Int {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        }
    }
}
