package com.example

import android.Manifest
import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.BrightnessMode
import com.example.data.RideSettings
import com.example.data.db.TripEntity
import com.example.data.db.TripPointEntity
import com.example.music.MusicPlaybackState
import com.example.nav.MapSdkAvailability
import com.example.nav.NavState
import com.example.ride.RideState
import com.example.ui.DashboardScreen
import com.example.ui.FeaturePermissionScope
import com.example.ui.FloatingMediaPlaybackOverlay
import com.example.ui.FloatingRideSpeedometerOverlay
import com.example.ui.MapsScreen
import com.example.ui.PermissionFlowScreen
import com.example.ui.TripDetailScreen
import com.example.ui.VoiceCommandFeedbackOverlay
import com.example.ui.theme.RideModeTheme
import com.example.voice.VoiceCommandCategory
import com.example.voice.VoiceCommandUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h360dp-land-mdpi")
class LayoutNodeLifecycleRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun voiceCommandFeedbackOverlay_rapidModeTransitionsDoNotDetachUnownedNodes() {
        var voiceState by mutableStateOf(VoiceCommandUiState())

        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    VoiceCommandFeedbackOverlay(
                        voiceState = voiceState,
                        autoDismissMillis = 0L
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // HIDDEN -> LISTENING
        voiceState = VoiceCommandUiState(
            isListening = true,
            handsFreeEnabled = true,
            audioLevel = 0.8f,
            lastTranscript = "Navigate home"
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("voice_listening_overlay").assertIsDisplayed()

        // LISTENING -> CONFIRMED
        voiceState = VoiceCommandUiState(
            isListening = false,
            confirmedCategory = VoiceCommandCategory.NAVIGATION,
            confirmedActionLabel = "NAVIGATING • Home",
            confirmedTranscript = "Navigate home",
            confirmationId = 1L
        )
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("voice_confirmation_overlay").assertIsDisplayed()

        // CONFIRMED -> HIDDEN
        voiceState = VoiceCommandUiState(isListening = false, confirmationId = 0L)
        composeRule.waitForIdle()

        // HIDDEN -> LISTENING -> HIDDEN (direct cancellation without confirmation)
        voiceState = VoiceCommandUiState(isListening = true, lastTranscript = "Play")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("voice_listening_overlay").assertIsDisplayed()

        voiceState = VoiceCommandUiState(isListening = false, confirmationId = 0L)
        composeRule.waitForIdle()
    }

    @Test
    fun floatingSpeedometerAndMediaOverlays_toggleExpandMinimizeRestoreWithoutCrashing() {
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    FloatingRideSpeedometerOverlay(
                        rideState = RideState(
                            isRiding = true,
                            speedMps = 18.0f,
                            hasLocationFix = true,
                            gpsAccuracyM = 5.0f
                        ),
                        settings = RideSettings()
                    )
                    FloatingMediaPlaybackOverlay(
                        player = null,
                        playback = MusicPlaybackState(
                            isConnected = true,
                            isPlaying = true,
                            currentTitle = "Born to Be Wild",
                            currentArtist = "Steppenwolf"
                        )
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // Cycle floating speedometer: compact -> expanded -> minimized pill -> restored
        composeRule.onNodeWithTag("floating_speedometer_overlay").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("floating_speedometer_overlay").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("floating_speedometer_pill").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("floating_speedometer_overlay").assertIsDisplayed()

        // Cycle floating media overlay: compact -> expanded -> minimized pill -> restored
        composeRule.onNodeWithTag("media_overlay_expand_area", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_overlay_hide_button", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_overlay_restore_pill").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("media_playback_overlay").assertIsDisplayed()
    }

    @Test
    fun permissionFlowScreen_withNoMissingPermissions_invokesOnFinishedExactlyOnce() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)

        var finishCount = 0
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                PermissionFlowScreen(
                    scope = FeaturePermissionScope.VOICE_COMMAND,
                    onFinished = { finishCount++ },
                    onBack = {}
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(1, finishCount)
    }

    @Test
    fun dashboardScreen_interactiveStateTransitionsAt800x360And800x310_remainStable() {
        var boxHeightDp by mutableStateOf(360.dp)
        var rideState by mutableStateOf(RideState(isRiding = false))
        var navState by mutableStateOf(NavState(isNavigating = false))
        var voiceState by mutableStateOf(VoiceCommandUiState())
        var isBatteryExempt by mutableStateOf(false)

        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = boxHeightDp)) {
                    DashboardScreen(
                        rideState = rideState,
                        navState = navState,
                        settings = RideSettings(),
                        musicPlayback = MusicPlaybackState(),
                        voiceState = voiceState,
                        isBatteryExempt = isBatteryExempt,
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
        composeRule.onNodeWithTag("ride_toggle_button").assertIsDisplayed()

        // Transition to riding + active navigation + voice listening + completed trip banner at 800x310dp
        boxHeightDp = 310.dp
        rideState = RideState(
            isRiding = true,
            speedMps = 25.0f,
            distanceKm = 12.3,
            elapsedSec = 900L,
            lastCompletedTripId = 7L,
            lastCompletedTripSummary = "12.30 km • 90 pts"
        )
        navState = NavState(
            isNavigating = true,
            nextInstruction = "Turn left onto Oak St",
            distanceToTurnMeters = 180,
            eta = "9 min"
        )
        voiceState = VoiceCommandUiState(isListening = true, statusBanner = "Listening...")
        isBatteryExempt = true
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("ride_toggle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_nav_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("tile_maps").assertIsDisplayed()
        composeRule.onNodeWithTag("tile_sos").assertIsDisplayed()

        // Transition back to compact 800x360dp idle state
        boxHeightDp = 360.dp
        rideState = RideState(isRiding = false)
        navState = NavState(isNavigating = false)
        voiceState = VoiceCommandUiState(isListening = false)
        isBatteryExempt = false
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("ride_toggle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("tile_settings").assertIsDisplayed()
    }

    @Test
    fun musicScreen_rendersAndTogglesTabsAtCompactLandscapeWithoutCrashing() {
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    com.example.ui.MusicScreen(
                        playback = MusicPlaybackState(
                            isConnected = true,
                            isPlaying = true,
                            currentTitle = "Born to Be Wild",
                            currentArtist = "Steppenwolf"
                        ),
                        library = com.example.music.MusicLibrary(),
                        voiceState = VoiceCommandUiState(),
                        hasMediaListenerAccess = false,
                        externalSessions = emptyList(),
                        selectedMediaPackage = null,
                        externalNowPlaying = null,
                        knownMusicApps = emptyList(),
                        streamVolumePercent = 80,
                        onRefreshLibrary = {},
                        onPlayTracks = { _, _ -> },
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onSeekTo = {},
                        onAdjustVolume = {},
                        onSelectExternalSession = {},
                        onExternalPlayPause = {},
                        onExternalSkipNext = {},
                        onExternalSkipPrevious = {},
                        onExternalSeekTo = {},
                        onAdjustStreamVolume = {},
                        onGrantMediaAccess = {},
                        onOpenMusicApp = {},
                        onTriggerVoiceCommand = {},
                        onBack = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("music_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("music_voice_button").assertIsDisplayed()
    }

    @Test
    fun mapSdkAvailability_rejectsNumericAndPlaceholderKeysAndIntegerBundleMetadata() {
        assertFalse(MapSdkAvailability.isValidApiKey(null))
        assertFalse(MapSdkAvailability.isValidApiKey(""))
        assertFalse(MapSdkAvailability.isValidApiKey("1000"))
        assertFalse(MapSdkAvailability.isValidApiKey("YOUR_GOOGLE_MAPS_API_KEY"))
        assertFalse(MapSdkAvailability.isValidApiKey("short"))
        assertTrue(MapSdkAvailability.isValidApiKey("AIzaSyDemoValidTestKey1234567890"))

        val app = ApplicationProvider.getApplicationContext<Application>()
        val appInfo = app.packageManager.getApplicationInfo(
            app.packageName,
            android.content.pm.PackageManager.GET_META_DATA
        )
        val originalMeta = appInfo.metaData
        try {
            // Simulate aapt2 compiling android:value="1000" as an integer into manifest metaData
            val intBundle = android.os.Bundle().apply {
                putInt("com.google.android.geo.API_KEY", 1000)
            }
            appInfo.metaData = intBundle
            assertFalse(MapSdkAvailability.hasValidManifestMapsKey(app))
            assertFalse(MapSdkAvailability.tryInitializeMapsSdk(app))
        } finally {
            appInfo.metaData = originalMeta
        }
    }

    @Test
    fun mapsScreen_withUnconfiguredMapsKey_rendersFallbackCanvasAndRemeasuresSafely() {
        var boxHeightDp by mutableStateOf(360.dp)
        var rideState by mutableStateOf(
            RideState(
                isRiding = true,
                speedMps = 19.5f,
                latitude = 37.7749,
                longitude = -122.4194,
                hasLocationFix = true,
                bearing = 90f
            )
        )
        var navState by mutableStateOf(NavState())

        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = boxHeightDp)) {
                    MapsScreen(
                        rideState = rideState,
                        navState = navState,
                        settings = RideSettings(),
                        voiceState = VoiceCommandUiState(),
                        predictions = emptyList(),
                        selectedDestination = null,
                        onStartLocationUpdates = {},
                        onStopLocationUpdates = {},
                        onSearchQueryChange = {},
                        onSelectPrediction = {},
                        onNavigateToPlace = {},
                        onNavigateToCoordinates = { _, _ -> },
                        onSaveHome = {},
                        onSaveWork = {},
                        onStopNavigation = {},
                        onTriggerVoiceCommand = {},
                        onBack = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("maps_fallback_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("maps_api_key_notice").assertIsDisplayed()
        composeRule.onNodeWithTag("maps_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("maps_speedometer_overlay").assertIsDisplayed()

        // Open offline dialog, resize container, and update active navigation state
        composeRule.onNodeWithTag("maps_offline_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("offline_dialog_done").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        boxHeightDp = 310.dp
        navState = NavState(
            isNavigating = true,
            destinationName = "Twin Peaks",
            nextInstruction = "Continue north",
            distanceToTurnMeters = 450,
            eta = "8 min"
        )
        rideState = rideState.copy(speedMps = 22.0f, bearing = 180f)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("next_turn_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("maps_fallback_canvas").assertIsDisplayed()
    }

    @Test
    fun tripDetailScreen_withPointsAndUnconfiguredMapsKey_rendersFallbackRouteAndDeleteModalSafely() {
        val t0 = 1_700_300_000_000L
        val trip = TripEntity(
            id = 12L,
            startTime = t0,
            endTime = t0 + 120_000L,
            distanceKm = 2.8,
            maxSpeed = 72f,
            avgSpeed = 48f,
            movingTimeSec = 110L,
            stoppedTimeSec = 10L,
            isFinished = true
        )
        val points = listOf(
            TripPointEntity(tripId = 12L, lat = 37.7749, lng = -122.4194, speed = 12f, timestamp = t0),
            TripPointEntity(tripId = 12L, lat = 37.7810, lng = -122.4120, speed = 20f, timestamp = t0 + 120_000L)
        )

        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    TripDetailScreen(
                        trip = trip,
                        points = points,
                        settings = RideSettings(),
                        onExportGpx = { true },
                        onDeleteTrip = {},
                        onBack = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("trip_detail_fallback_map").assertIsDisplayed()
        composeRule.onNodeWithTag("trip_detail_speed_chart").assertIsDisplayed()
        composeRule.onNodeWithTag("delete_trip_button").performClick()
        composeRule.waitForIdle()
    }
}
