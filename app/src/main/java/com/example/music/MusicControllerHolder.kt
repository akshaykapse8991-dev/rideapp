package com.example.music

import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class MusicPlaybackState(
    val isConnected: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val currentTitle: String = "No Track Loaded",
    val currentArtist: String = "Select a track from Library",
    val currentAlbum: String = "",
    val artworkUri: Uri? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val appVolumePercent: Int = 80,
    val queueCount: Int = 0,
    val currentIndex: Int = 0,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false
)

class MusicControllerHolder(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _playbackState = MutableStateFlow(MusicPlaybackState())
    val playbackState: StateFlow<MusicPlaybackState> = _playbackState.asStateFlow()

    private val _mediaController = MutableStateFlow<MediaController?>(null)
    val mediaController: StateFlow<MediaController?> = _mediaController.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var progressJob: Job? = null
    private var pendingAction: ((MediaController) -> Unit)? = null

    fun connectIfNeeded() {
        if (controller != null || controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, RideMediaService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching {
                    val ctrl = future.get()
                    controller = ctrl
                    _mediaController.value = ctrl
                    attachListener(ctrl)
                    syncFromPlayer(ctrl)
                    startProgressPolling()
                    pendingAction?.let { action ->
                        pendingAction = null
                        action(ctrl)
                    }
                }.onFailure {
                    controllerFuture = null
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }

    private fun runOrQueue(action: (MediaController) -> Unit) {
        val ctrl = controller
        if (ctrl != null) {
            action(ctrl)
        } else {
            pendingAction = action
            connectIfNeeded()
        }
    }

    private fun attachListener(ctrl: MediaController) {
        ctrl.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = syncFromPlayer(ctrl)
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = syncFromPlayer(ctrl)
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = syncFromPlayer(ctrl)
            override fun onPlaybackStateChanged(playbackState: Int) = syncFromPlayer(ctrl)
            override fun onAvailableCommandsChanged(availableCommands: Player.Commands) = syncFromPlayer(ctrl)
        })
    }

    private fun startProgressPolling() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                controller?.let { ctrl ->
                    if (ctrl.isPlaying) {
                        syncFromPlayer(ctrl)
                    }
                }
                delay(500L)
            }
        }
    }

    private fun syncFromPlayer(ctrl: MediaController) {
        val item = ctrl.currentMediaItem
        val meta = ctrl.mediaMetadata
        val title = meta.title?.toString()?.takeIf { it.isNotBlank() }
            ?: item?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
            ?: if (ctrl.mediaItemCount == 0) "No Track Loaded" else "Unknown Track"
        val artist = meta.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: item?.mediaMetadata?.artist?.toString()?.takeIf { it.isNotBlank() }
            ?: if (ctrl.mediaItemCount == 0) "Select a track from Library" else "Unknown Artist"
        val album = meta.albumTitle?.toString()
            ?: item?.mediaMetadata?.albumTitle?.toString()
            ?: ""
        val artUri = meta.artworkUri ?: item?.mediaMetadata?.artworkUri

        _playbackState.update {
            it.copy(
                isConnected = true,
                isPlaying = ctrl.isPlaying,
                isBuffering = ctrl.playbackState == Player.STATE_BUFFERING,
                currentTitle = title,
                currentArtist = artist,
                currentAlbum = album,
                artworkUri = artUri,
                positionMs = ctrl.currentPosition.coerceAtLeast(0L),
                durationMs = ctrl.duration.coerceAtLeast(0L),
                queueCount = ctrl.mediaItemCount,
                currentIndex = ctrl.currentMediaItemIndex.coerceAtLeast(0),
                hasNext = ctrl.hasNextMediaItem(),
                hasPrevious = ctrl.hasPreviousMediaItem()
            )
        }
    }

    fun playTracks(tracks: List<AudioTrack>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        runOrQueue { ctrl ->
            val items = tracks.map { track ->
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
            ctrl.setMediaItems(items, startIndex.coerceIn(0, items.lastIndex), 0L)
            ctrl.volume = (_playbackState.value.appVolumePercent / 100f).coerceIn(0.05f, 1f)
            ctrl.prepare()
            ctrl.play()
            syncFromPlayer(ctrl)
        }
    }

    fun togglePlayPause() {
        runOrQueue { ctrl ->
            if (ctrl.isPlaying) ctrl.pause() else ctrl.play()
            syncFromPlayer(ctrl)
        }
    }

    fun skipNext() {
        runOrQueue { ctrl ->
            if (ctrl.hasNextMediaItem()) {
                ctrl.seekToNextMediaItem()
            } else if (ctrl.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT)) {
                ctrl.seekToNext()
            }
            syncFromPlayer(ctrl)
        }
    }

    fun skipPrevious() {
        runOrQueue { ctrl ->
            if (ctrl.currentPosition > 3_000L) {
                ctrl.seekTo(0L)
            } else if (ctrl.hasPreviousMediaItem()) {
                ctrl.seekToPreviousMediaItem()
            } else if (ctrl.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS)) {
                ctrl.seekToPrevious()
            }
            syncFromPlayer(ctrl)
        }
    }

    fun seekTo(positionMs: Long) {
        runOrQueue { ctrl ->
            ctrl.seekTo(positionMs.coerceAtLeast(0L))
            syncFromPlayer(ctrl)
        }
    }

    fun adjustAppVolume(deltaPercent: Int) {
        val next = (_playbackState.value.appVolumePercent + deltaPercent).coerceIn(10, 100)
        _playbackState.update { it.copy(appVolumePercent = next) }
        controller?.volume = next / 100f

        // Also step system STREAM_MUSIC when hitting boundaries or big adjustments for helmet BT
        val dir = if (deltaPercent > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        runCatching { audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0) }
    }

    fun release() {
        progressJob?.cancel()
        pendingAction = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        _mediaController.value = null
    }
}
