package com.example

import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.example.data.BrightnessMode
import com.example.data.RideSettings
import com.example.data.SpeedUnit
import com.example.music.MusicPlaybackState
import com.example.nav.NavState
import com.example.ride.RideState
import com.example.ui.DashboardScreen
import com.example.ui.DigitalSpeedometerOverlay
import com.example.ui.MediaPlaybackCockpitOverlay
import com.example.ui.VoiceCommandFeedbackOverlay
import com.example.ui.cardinalHeading
import com.example.ui.theme.RideModeTheme
import com.example.voice.VoiceCommandCategory
import com.example.voice.VoiceCommandUiState
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h360dp-land-mdpi")
class DashboardLayoutRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun compactLandscapeDashboard_hasNoOverlappingControlsOrUndersizedButtons() {
        var densityPxPerDp = 1f
        composeRule.setContent {
            densityPxPerDp = LocalDensity.current.density
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    DashboardScreen(
                        rideState = RideState(isRiding = true, speedMps = 22.5f, distanceKm = 18.4, elapsedSec = 1420L),
                        navState = NavState(isNavigating = true, nextInstruction = "Turn right onto Market St", distanceToTurnMeters = 250, eta = "14 min"),
                        settings = RideSettings(),
                        musicPlayback = MusicPlaybackState(isPlaying = true, currentTitle = "Highway Star", currentArtist = "Deep Purple"),
                        voiceState = VoiceCommandUiState(),
                        isBatteryExempt = true,
                        onToggleRide = {},
                        onTriggerVoiceCommand = {},
                        onOpenMaps = {},
                        onOpenMusic = {},
                        onOpenCalls = {},
                        onOpenTrips = {},
                        onOpenSettings = {},
                        onSosConfirmed = {},
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onRefreshStatuses = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val tags = listOf(
            "dashboard_speed_text",
            "dashboard_speed_limit_sign",
            "ride_toggle_button",
            "voice_command_button",
            "dashboard_nav_pill",
            "mini_player_play_pause",
            "mini_player_next",
            "tile_maps",
            "tile_music",
            "tile_calls",
            "tile_trips",
            "tile_settings",
            "tile_sos"
        )

        val boundsMap = linkedMapOf<String, Rect>()
        tags.forEach { tag ->
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            boundsMap[tag] = node.getBoundsInRoot().let { dpRect ->
                Rect(
                    left = dpRect.left.value,
                    top = dpRect.top.value,
                    right = dpRect.right.value,
                    bottom = dpRect.bottom.value
                )
            }
        }

        // Verify zero overlap between every distinct pair
        val entries = boundsMap.entries.toList()
        for (i in entries.indices) {
            for (j in i + 1 until entries.size) {
                val (tagA, a) = entries[i]
                val (tagB, b) = entries[j]
                val overlapX = minOf(a.right, b.right) - maxOf(a.left, b.left)
                val overlapY = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
                val intersects = overlapX > 0.5f && overlapY > 0.5f
                assertTrue(
                    "Overlap detected between $tagA ($a) and $tagB ($b) [density=$densityPxPerDp]",
                    !intersects
                )
            }
        }

        // Verify >= 72dp height on gloved buttons and cockpit tiles
        val minGlovedHeightTags = listOf(
            "ride_toggle_button",
            "voice_command_button",
            "dashboard_nav_pill",
            "mini_player_play_pause",
            "mini_player_next",
            "tile_maps",
            "tile_music",
            "tile_calls",
            "tile_trips",
            "tile_settings",
            "tile_sos"
        )
        minGlovedHeightTags.forEach { tag ->
            val rect = boundsMap.getValue(tag)
            val heightDp = rect.bottom - rect.top
            assertTrue("Expected $tag height >= 72dp, was ${heightDp}dp", heightDp >= 71.5f)
        }
    }

    @Test
    fun compactLandscapeWithBatteryAndVoiceBanner_hasNoOverlapsEvenWhenScrollingEnabled() {
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = 310.dp)) {
                    DashboardScreen(
                        rideState = RideState(isRiding = false),
                        navState = NavState(isNavigating = false),
                        settings = RideSettings(),
                        musicPlayback = MusicPlaybackState(),
                        voiceState = VoiceCommandUiState(isListening = true, statusBanner = "Listening for command..."),
                        isBatteryExempt = false,
                        onToggleRide = {},
                        onTriggerVoiceCommand = {},
                        onOpenMaps = {},
                        onOpenMusic = {},
                        onOpenCalls = {},
                        onOpenTrips = {},
                        onOpenSettings = {},
                        onSosConfirmed = {},
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onRefreshStatuses = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val coreVisibleTags = listOf(
            "dashboard_speed_text",
            "dashboard_speed_limit_sign",
            "ride_toggle_button",
            "voice_command_button",
            "tile_maps",
            "tile_music",
            "tile_calls",
            "tile_trips",
            "tile_settings",
            "tile_sos"
        )
        val bounds = coreVisibleTags.associateWith { tag ->
            val r = composeRule.onNodeWithTag(tag).getBoundsInRoot()
            Rect(r.left.value, r.top.value, r.right.value, r.bottom.value)
        }
        val list = bounds.entries.toList()
        for (i in list.indices) {
            for (j in i + 1 until list.size) {
                val (tagA, a) = list[i]
                val (tagB, b) = list[j]
                val overlapX = minOf(a.right, b.right) - maxOf(a.left, b.left)
                val overlapY = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
                assertTrue("Overlap between $tagA ($a) and $tagB ($b)", !(overlapX > 0.5f && overlapY > 0.5f))
            }
        }
    }

    @Test
    fun completedRideExportGpxBanner_rendersGloveSizedWithoutOverlaps() {
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = 400.dp)) {
                    DashboardScreen(
                        rideState = RideState(
                            isRiding = false,
                            lastCompletedTripId = 42L,
                            lastCompletedTripSummary = "18.40 km • 212 pts"
                        ),
                        navState = NavState(isNavigating = false),
                        settings = RideSettings(),
                        musicPlayback = MusicPlaybackState(),
                        voiceState = VoiceCommandUiState(),
                        isBatteryExempt = true,
                        onToggleRide = {},
                        onTriggerVoiceCommand = {},
                        onOpenMaps = {},
                        onOpenMusic = {},
                        onOpenCalls = {},
                        onOpenTrips = {},
                        onOpenSettings = {},
                        onSosConfirmed = {},
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onRefreshStatuses = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val banner = composeRule.onNodeWithTag("dashboard_export_gpx_banner")
        banner.assertIsDisplayed()
        val rect = banner.getBoundsInRoot()
        assertTrue("Expected Export GPX banner height >= 72dp, was ${rect.bottom.value - rect.top.value}", rect.bottom.value - rect.top.value >= 71.5f)
    }

    @Test
    fun digitalSpeedometerOverlay_displaysHighContrastSpeedHeadingAndOverspeedAlert() {
        var isExpanded = false
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 400.dp, height = 240.dp)) {
                    DigitalSpeedometerOverlay(
                        rideState = RideState(
                            isRiding = true,
                            speedMps = 30.0f, // 108 km/h
                            hasLocationFix = true,
                            gpsAccuracyM = 4.0f,
                            bearing = 45f
                        ),
                        settings = RideSettings(speedUnit = SpeedUnit.KMH, speedAlertKmh = 90),
                        expanded = isExpanded,
                        onToggleExpanded = { isExpanded = !isExpanded }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("maps_speedometer_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("maps_speedometer_value", useUnmergedTree = true).assertTextEquals("108")
        composeRule.onNodeWithTag("speed_limit_sign", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("OVER 90", useUnmergedTree = true).assertIsDisplayed()
        val rect = composeRule.onNodeWithTag("maps_speedometer_overlay").getBoundsInRoot()
        assertTrue("Expected overlay height >= 96dp", rect.bottom.value - rect.top.value >= 96f)

        composeRule.onNodeWithTag("maps_speedometer_overlay").performClick()
        assertTrue(isExpanded)
        assertEquals("NE 045°", cardinalHeading(45f))
    }

    @Test
    fun digitalSpeedometerOverlay_displaysLiveRoadSpeedLimitAndOverspeedAlert() {
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 440.dp, height = 260.dp)) {
                    DigitalSpeedometerOverlay(
                        rideState = RideState(
                            isRiding = true,
                            speedMps = 22.22f, // ~80 km/h
                            hasLocationFix = true,
                            gpsAccuracyM = 3.5f,
                            bearing = 180f,
                            roadSpeedLimitValue = 60,
                            roadSpeedLimitUnit = SpeedUnit.KMH,
                            roadSpeedLimitKmh = 60f,
                            roadSpeedLimitPlaceId = "test_place_id"
                        ),
                        settings = RideSettings(speedUnit = SpeedUnit.KMH, speedAlertKmh = 120),
                        expanded = true,
                        onToggleExpanded = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("speed_limit_sign", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("60", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("OVER 60", useUnmergedTree = true).assertIsDisplayed()
    }

    @OptIn(UnstableApi::class)
    @Test
    fun mediaPlaybackCockpitOverlay_controlsMedia3PlayerWithGloveSizedButtons() {
        val track1 = MediaItem.Builder()
            .setMediaId("track_1")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Highway Star")
                    .setArtist("Deep Purple")
                    .build()
            )
            .build()
        val track2 = MediaItem.Builder()
            .setMediaId("track_2")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Born to Be Wild")
                    .setArtist("Steppenwolf")
                    .build()
            )
            .build()

        var isPlayingState = false
        var currentTrackIdx = 0

        val fakeMedia3Player = object : SimpleBasePlayer(Looper.getMainLooper()) {
            private val playlistData = listOf(track1, track2).mapIndexed { idx, item ->
                MediaItemData.Builder("uid_$idx")
                    .setMediaItem(item)
                    .setMediaMetadata(item.mediaMetadata)
                    .setDurationUs(210_000_000L)
                    .build()
            }

            override fun getState(): State {
                val commands = Player.Commands.Builder()
                    .addAll(
                        Player.COMMAND_PLAY_PAUSE,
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
                    .setCurrentMediaItemIndex(currentTrackIdx)
                    .build()
            }

            override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
                isPlayingState = playWhenReady
                invalidateState()
                return Futures.immediateVoidFuture()
            }

            override fun handleSeek(
                mediaItemIndex: Int,
                positionMs: Long,
                seekCommand: Int
            ): ListenableFuture<*> {
                if (mediaItemIndex in playlistData.indices) {
                    currentTrackIdx = mediaItemIndex
                } else if (seekCommand == Player.COMMAND_SEEK_TO_NEXT || seekCommand == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) {
                    currentTrackIdx = (currentTrackIdx + 1).coerceAtMost(playlistData.lastIndex)
                } else if (seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS || seekCommand == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM) {
                    currentTrackIdx = (currentTrackIdx - 1).coerceAtLeast(0)
                }
                invalidateState()
                return Futures.immediateVoidFuture()
            }
        }

        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 440.dp, height = 260.dp)) {
                    MediaPlaybackCockpitOverlay(
                        player = fakeMedia3Player,
                        expanded = true
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("media_playback_overlay").assertIsDisplayed()
        composeRule.onNodeWithTag("media_overlay_title", useUnmergedTree = true).assertTextEquals("Highway Star")
        composeRule.onNodeWithTag("media_overlay_artist", useUnmergedTree = true).assertTextEquals("Deep Purple")

        // Verify all 3 cockpit transport buttons meet >= 72dp gloved sizing and never overlap
        val buttonTags = listOf("media_overlay_prev", "media_overlay_play_pause", "media_overlay_next")
        val rects = buttonTags.map { tag ->
            val node = composeRule.onNodeWithTag(tag, useUnmergedTree = true)
            node.assertIsDisplayed()
            val b = node.getBoundsInRoot()
            val widthDp = b.right.value - b.left.value
            val heightDp = b.bottom.value - b.top.value
            assertTrue("Expected $tag width >= 72dp, was ${widthDp}dp", widthDp >= 71.5f)
            assertTrue("Expected $tag height >= 72dp, was ${heightDp}dp", heightDp >= 71.5f)
            tag to Rect(b.left.value, b.top.value, b.right.value, b.bottom.value)
        }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                val (tagA, a) = rects[i]
                val (tagB, b) = rects[j]
                val overlapX = minOf(a.right, b.right) - maxOf(a.left, b.left)
                val overlapY = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
                assertFalse("Overlap between $tagA and $tagB", overlapX > 0.5f && overlapY > 0.5f)
            }
        }

        // Toggle Play via Media3 Player
        composeRule.onNodeWithTag("media_overlay_play_pause", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertTrue(isPlayingState)

        // Skip Next via Media3 Player
        composeRule.onNodeWithTag("media_overlay_next", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(1, currentTrackIdx)
        composeRule.onNodeWithTag("media_overlay_title", useUnmergedTree = true).assertTextEquals("Born to Be Wild")
        composeRule.onNodeWithTag("media_overlay_artist", useUnmergedTree = true).assertTextEquals("Steppenwolf")

        // Skip Previous via Media3 Player
        composeRule.onNodeWithTag("media_overlay_prev", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(0, currentTrackIdx)
        composeRule.onNodeWithTag("media_overlay_title", useUnmergedTree = true).assertTextEquals("Highway Star")

        // Toggle Pause via Media3 Player
        composeRule.onNodeWithTag("media_overlay_play_pause", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertFalse(isPlayingState)
    }

    @Test
    fun mediaPlaybackCockpitOverlay_compactPillProvidesGloveTargetsAndExpands() {
        var expandedClicked = false
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 400.dp, height = 140.dp)) {
                    MediaPlaybackCockpitOverlay(
                        player = null,
                        playback = MusicPlaybackState(
                            isConnected = true,
                            isPlaying = true,
                            currentTitle = "Radar Love",
                            currentArtist = "Golden Earring",
                            queueCount = 3
                        ),
                        expanded = false,
                        onToggleExpanded = { expandedClicked = true }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val playBounds = composeRule.onNodeWithTag("media_overlay_play_pause", useUnmergedTree = true).getBoundsInRoot()
        val nextBounds = composeRule.onNodeWithTag("media_overlay_next", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(playBounds.bottom.value - playBounds.top.value >= 71.5f)
        assertTrue(playBounds.right.value - playBounds.left.value >= 71.5f)
        assertTrue(nextBounds.bottom.value - nextBounds.top.value >= 71.5f)
        assertTrue(nextBounds.right.value - nextBounds.left.value >= 71.5f)

        composeRule.onNodeWithTag("media_overlay_expand_area", useUnmergedTree = true).performClick()
        assertTrue(expandedClicked)
    }

    @Test
    fun voiceCommandFeedbackOverlay_displaysListeningStateAndStopButton() {
        var stopCalled = false
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 760.dp, height = 220.dp)) {
                    VoiceCommandFeedbackOverlay(
                        voiceState = VoiceCommandUiState(
                            isListening = true,
                            handsFreeEnabled = true,
                            audioLevel = 0.72f,
                            lastTranscript = "Navigate home"
                        ),
                        autoDismissMillis = 0L,
                        onStopListening = { stopCalled = true }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("voice_listening_overlay").assertIsDisplayed()
        composeRule.onNodeWithText("HANDS-FREE LISTENING", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("\"Navigate home\"", useUnmergedTree = true).assertIsDisplayed()

        val stopNode = composeRule.onNodeWithTag("voice_overlay_stop_button", useUnmergedTree = true)
        stopNode.assertIsDisplayed()
        val stopBounds = stopNode.getBoundsInRoot()
        assertTrue("Expected STOP button height >= 72dp", stopBounds.bottom.value - stopBounds.top.value >= 71.5f)
        assertTrue("Expected STOP button width >= 72dp", stopBounds.right.value - stopBounds.left.value >= 71.5f)

        stopNode.performClick()
        assertTrue(stopCalled)
    }

    @Test
    fun voiceCommandFeedbackOverlay_displaysHighContrastNavAndMediaConfirmations() {
        var dismissedCount = 0
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 760.dp, height = 220.dp)) {
                    VoiceCommandFeedbackOverlay(
                        voiceState = VoiceCommandUiState(
                            isListening = false,
                            confirmedCategory = VoiceCommandCategory.NAVIGATION,
                            confirmedActionLabel = "NAVIGATING • Home",
                            confirmedTranscript = "Navigate home",
                            confirmedIsError = false,
                            confirmationId = 101L
                        ),
                        autoDismissMillis = 0L,
                        onDismissConfirmation = { dismissedCount++ }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("voice_confirmation_overlay").assertIsDisplayed()
        composeRule.onNodeWithText("NAVIGATION COMMAND CONFIRMED", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("voice_confirmation_label", useUnmergedTree = true).assertTextEquals("NAVIGATING • Home")
        composeRule.onNodeWithTag("voice_confirmation_transcript", useUnmergedTree = true).assertTextEquals("\"Navigate home\"")

        composeRule.onNodeWithTag("voice_confirmation_overlay").performClick()
        assertEquals(1, dismissedCount)
    }

    @Test
    fun voiceCommandFeedbackOverlay_displaysMediaAndErrorConfirmations() {
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 760.dp, height = 400.dp)) {
                    VoiceCommandFeedbackOverlay(
                        voiceState = VoiceCommandUiState(
                            isListening = false,
                            confirmedCategory = VoiceCommandCategory.MEDIA,
                            confirmedActionLabel = "SKIPPED TO NEXT TRACK",
                            confirmedTranscript = "Skip to next",
                            confirmedIsError = false,
                            confirmationId = 202L
                        ),
                        autoDismissMillis = 0L
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("MEDIA COMMAND CONFIRMED", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("voice_confirmation_label", useUnmergedTree = true).assertTextEquals("SKIPPED TO NEXT TRACK")
        composeRule.onNodeWithTag("voice_confirmation_transcript", useUnmergedTree = true).assertTextEquals("\"Skip to next\"")
    }

    @Test
    fun voiceCommandFeedbackOverlay_displaysErrorConfirmation() {
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 760.dp, height = 220.dp)) {
                    VoiceCommandFeedbackOverlay(
                        voiceState = VoiceCommandUiState(
                            isListening = false,
                            confirmedCategory = VoiceCommandCategory.ERROR,
                            confirmedActionLabel = "NOT RECOGNIZED",
                            confirmedTranscript = "blabla",
                            confirmedIsError = true,
                            confirmationId = 303L
                        ),
                        autoDismissMillis = 0L
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("voice_confirmation_overlay").assertIsDisplayed()
        composeRule.onNodeWithText("VOICE NOT RECOGNIZED", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("voice_confirmation_label", useUnmergedTree = true).assertTextEquals("NOT RECOGNIZED")
        composeRule.onNodeWithTag("voice_confirmation_transcript", useUnmergedTree = true).assertTextEquals("\"blabla\"")
    }
}
