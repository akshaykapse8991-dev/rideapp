package com.example

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import com.example.music.HelmetMediaEventBus
import com.example.music.HelmetMediaSessionBridge
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HelmetMediaSessionRobolectricTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        HelmetMediaEventBus.clear()
    }

    @After
    fun tearDown() {
        HelmetMediaEventBus.clear()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun helmetMediaSessionBridge_handlesPlayPauseNextPreviousHardwareKeyEvents() {
        val tracks = listOf(
            "Highway Star" to "Deep Purple",
            "Born to Be Wild" to "Steppenwolf",
            "Radar Love" to "Golden Earring"
        ).mapIndexed { idx, (title, artist) ->
            MediaItem.Builder()
                .setMediaId("track_$idx")
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(title)
                        .setArtist(artist)
                        .build()
                )
                .build()
        }

        var isPlayingState = false
        var currentIndex = 0
        var positionMs = 0L

        val fakePlayer = object : SimpleBasePlayer(Looper.getMainLooper()) {
            private val playlistData = tracks.mapIndexed { idx, item ->
                MediaItemData.Builder("uid_$idx")
                    .setMediaItem(item)
                    .setMediaMetadata(item.mediaMetadata)
                    .setDurationUs(200_000_000L)
                    .build()
            }

            override fun getState(): State {
                val commands = Player.Commands.Builder()
                    .addAll(
                        Player.COMMAND_PLAY_PAUSE,
                        Player.COMMAND_PREPARE,
                        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_NEXT,
                        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_PREVIOUS,
                        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                        Player.COMMAND_SEEK_TO_MEDIA_ITEM,
                        Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                        Player.COMMAND_GET_METADATA
                    )
                    .build()
                return State.Builder()
                    .setAvailableCommands(commands)
                    .setPlaybackState(Player.STATE_READY)
                    .setPlayWhenReady(isPlayingState, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                    .setPlaylist(playlistData)
                    .setCurrentMediaItemIndex(currentIndex)
                    .setContentPositionMs { positionMs }
                    .build()
            }

            override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
                isPlayingState = playWhenReady
                invalidateState()
                return Futures.immediateVoidFuture()
            }

            override fun handleSeek(
                mediaItemIndex: Int,
                posMs: Long,
                seekCommand: Int
            ): ListenableFuture<*> {
                if (mediaItemIndex in playlistData.indices) {
                    currentIndex = mediaItemIndex
                } else if (seekCommand == Player.COMMAND_SEEK_TO_NEXT || seekCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) {
                    currentIndex = (currentIndex + 1).coerceAtMost(playlistData.lastIndex)
                    positionMs = 0L
                } else if (seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS || seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) {
                    currentIndex = (currentIndex - 1).coerceAtLeast(0)
                    positionMs = 0L
                }
                if (posMs >= 0L && mediaItemIndex == currentIndex) {
                    positionMs = posMs
                }
                invalidateState()
                return Futures.immediateVoidFuture()
            }
        }

        val bridge = HelmetMediaSessionBridge(context = context, player = fakePlayer)
        try {
            assertTrue(bridge.mediaSessionCompat.isActive)

            // 1. Helmet hardware PLAY button
            assertTrue(bridge.handleIntent(mediaButtonIntent(KeyEvent.KEYCODE_MEDIA_PLAY)))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(isPlayingState)
            assertEquals(
                PlaybackStateCompat.STATE_PLAYING,
                bridge.mediaSessionCompat.controller.playbackState?.state
            )
            assertEquals("HELMET PLAY", HelmetMediaEventBus.events.value?.actionLabel)

            // 2. Helmet hardware NEXT button
            assertTrue(bridge.handleIntent(mediaButtonIntent(KeyEvent.KEYCODE_MEDIA_NEXT)))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1, currentIndex)
            assertEquals(
                "Born to Be Wild",
                bridge.lastPublishedMetadata?.getString(MediaMetadataCompat.METADATA_KEY_TITLE)
            )
            assertEquals("HELMET NEXT", HelmetMediaEventBus.events.value?.actionLabel)

            // 3. Single-button Sena/Cardo HEADSETHOOK toggles pause -> play
            assertTrue(bridge.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_HEADSETHOOK)))
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(isPlayingState)
            assertEquals(
                PlaybackStateCompat.STATE_PAUSED,
                bridge.mediaSessionCompat.controller.playbackState?.state
            )

            assertTrue(bridge.handleIntent(mediaButtonIntent(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(isPlayingState)

            // 4. Helmet hardware PREVIOUS button when position <= 3s goes to previous track
            positionMs = 1_200L
            assertTrue(bridge.handleIntent(mediaButtonIntent(KeyEvent.KEYCODE_MEDIA_PREVIOUS)))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, currentIndex)
            assertEquals(
                "Highway Star",
                bridge.lastPublishedMetadata?.getString(MediaMetadataCompat.METADATA_KEY_TITLE)
            )
            assertEquals("HELMET PREV", HelmetMediaEventBus.events.value?.actionLabel)

            // 5. Helmet hardware PREVIOUS button when position > 3s restarts current track
            positionMs = 18_500L
            assertTrue(bridge.handleIntent(mediaButtonIntent(KeyEvent.KEYCODE_MEDIA_PREVIOUS)))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, currentIndex)
            assertEquals(0L, positionMs)
            assertEquals("HELMET RESTART", HelmetMediaEventBus.events.value?.actionLabel)

            // 6. Helmet hardware PAUSE button
            assertTrue(bridge.handleIntent(mediaButtonIntent(KeyEvent.KEYCODE_MEDIA_PAUSE)))
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(isPlayingState)
            assertNotNull(bridge.mediaSessionCompat.controller.playbackState)
        } finally {
            bridge.release()
        }
    }

    @OptIn(UnstableApi::class)
    @Test
    fun helmetMediaSessionBridge_invokesEmptyQueueCallbackWhenPlayPressedWithNoTracks() {
        var emptyQueueLoaded = false
        val emptyPlayer = object : SimpleBasePlayer(Looper.getMainLooper()) {
            override fun getState(): State {
                return State.Builder()
                    .setAvailableCommands(
                        Player.Commands.Builder().addAll(Player.COMMAND_PLAY_PAUSE).build()
                    )
                    .setPlaybackState(Player.STATE_IDLE)
                    .setPlaylist(emptyList())
                    .build()
            }
        }

        val bridge = HelmetMediaSessionBridge(
            context = context,
            player = emptyPlayer,
            onPlayWithEmptyQueue = { emptyQueueLoaded = true }
        )
        try {
            assertTrue(bridge.handleIntent(mediaButtonIntent(KeyEvent.KEYCODE_MEDIA_PLAY)))
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Expected empty-queue loader to trigger on hardware PLAY", emptyQueueLoaded)
        } finally {
            bridge.release()
        }
    }

    private fun mediaButtonIntent(keyCode: Int): Intent {
        return Intent(Intent.ACTION_MEDIA_BUTTON).apply {
            putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        }
    }
}
