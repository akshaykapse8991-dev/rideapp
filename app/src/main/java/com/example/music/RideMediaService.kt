package com.example.music

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.example.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Media3 MediaSessionService managing ExoPlayer + MediaSession + [HelmetMediaSessionBridge]
 * (`MediaSessionCompat`).
 * - Routes hardware media button presses from Bluetooth/wired motorcycle helmet communication
 *   systems (Play, Pause, Next, Previous, Seek) through `MediaSessionCompat` and
 *   `MediaButtonReceiver` to ExoPlayer, even when RideMode is backgrounded or screen-locked.
 * - Configures `handleAudioFocus = true` with `USAGE_MEDIA` so ExoPlayer ducks for TTS navigation
 *   prompts and pauses for incoming calls.
 */
class RideMediaService : MediaSessionService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var exoPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var helmetBridge: HelmetMediaSessionBridge? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.repeatMode = Player.REPEAT_MODE_ALL
        exoPlayer = player

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivityIntent)
            .build()

        helmetBridge = HelmetMediaSessionBridge(
            context = this,
            player = player,
            sessionActivityIntent = sessionActivityIntent,
            onPlayWithEmptyQueue = { loadAndPlayLocalLibrary() }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == Intent.ACTION_MEDIA_BUTTON) {
            helmetBridge?.handleIntent(intent)
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun loadAndPlayLocalLibrary() {
        val player = exoPlayer ?: return
        serviceScope.launch {
            val library = withContext(Dispatchers.IO) {
                LocalMusicRepository(this@RideMediaService).loadLibrary()
            }
            if (library.songs.isEmpty() || player.mediaItemCount > 0) return@launch
            val items = library.songs.map { track ->
                val artUri = ContentUris.withAppendedId(
                    Uri.parse("content://media/external/audio/albumart"),
                    track.albumId
                )
                MediaItem.Builder()
                    .setMediaId(track.id.toString())
                    .setUri(track.uri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(track.title)
                            .setArtist(track.artist)
                            .setAlbumTitle(track.album)
                            .setArtworkUri(artUri)
                            .build()
                    )
                    .build()
            }
            player.setMediaItems(items, 0, 0L)
            player.prepare()
            player.play()
            helmetBridge?.setActive(true)
            helmetBridge?.syncMetadata()
            helmetBridge?.syncPlaybackState()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        helmetBridge?.release()
        helmetBridge = null
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        exoPlayer = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
