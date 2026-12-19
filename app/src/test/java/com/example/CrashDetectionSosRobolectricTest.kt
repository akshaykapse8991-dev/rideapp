package com.example

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.BrightnessMode
import com.example.data.CrashSensitivity
import com.example.data.EmergencyContact
import com.example.ride.CrashDetector
import com.example.ride.RideState
import com.example.ride.SosLocationSnapshot
import com.example.ride.SosSmsDispatcher
import com.example.ui.CrashAlertOverlay
import com.example.ui.EmergencyContactsScreen
import com.example.ui.theme.RideModeTheme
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
class CrashDetectionSosRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun crashDetector_triggersOnGpsDropoutWithSustainedStillAccelerometer() {
        var detectedG = 0f
        var detectedDrop = 0f
        var triggerCount = 0
        val detector = CrashDetector { peakG, speedDrop ->
            detectedG = peakG
            detectedDrop = speedDrop
            triggerCount++
        }
        detector.setSensitivityG(CrashSensitivity.HIGH.gThreshold) // 3.2g

        val t0 = 5_000_000L
        detector.onLocationSpeed(16.0f, t0) // 57.6 km/h
        detector.onAccelerometerSample(36f, 0f, 0f, t0 + 150L) // ~3.67g > 3.2g
        assertEquals(0, triggerCount)

        // Simulate GPS freeze under overpass while phone rests flat at ~1g for 10+ seconds
        var t = t0 + 300L
        while (t <= t0 + 13_500L) {
            detector.onAccelerometerSample(0f, 9.81f, 0f, t)
            t += 200L
        }

        assertEquals(1, triggerCount)
        assertTrue(detectedG >= 3.5f)
        assertTrue(detectedDrop >= 50f)
    }

    @Test
    fun sosSmsDispatcher_formatsExactGpsLinkAndDispatchesToAllContacts() {
        val sentMessages = mutableListOf<Pair<String, String>>()
        val dispatcher = SosSmsDispatcher(
            context = context,
            hasSmsPermissionCheck = { true },
            smsSender = { phone, msg -> sentMessages.add(phone to msg) }
        )

        val contacts = listOf(
            EmergencyContact(name = "Alex", phone = "+15550101"),
            EmergencyContact(name = "Jordan", phone = "+15550102")
        )
        val location = SosLocationSnapshot(
            hasFix = true,
            latitude = 37.774929,
            longitude = -122.419416,
            accuracyM = 4.5f
        )

        val result = dispatcher.dispatchSosSms(
            contacts = contacts,
            location = location,
            peakG = 4.8f,
            speedDropKmh = 62f,
            isTestMode = false
        )

        assertEquals(2, result.smsSentCount)
        assertEquals(0, result.smsFailedCount)
        assertFalse(result.missingSmsPermission)
        assertFalse(result.noContacts)
        assertEquals("37.77493, -122.41942", result.coordTag)
        assertEquals(2, sentMessages.size)
        val body = sentMessages.first().second
        assertTrue(body.contains("RIDEMODE EMERGENCY SOS"))
        assertTrue(body.contains("4.8g impact"))
        assertTrue(body.contains("37.774929, -122.419416"))
        assertTrue(body.contains("https://maps.google.com/?q=37.774929,-122.419416"))
    }

    @Test
    fun sosSmsDispatcher_neverEmitsFakeNullIslandCoordsAndHandlesMissingPermission() {
        val noPermDispatcher = SosSmsDispatcher(
            context = context,
            hasSmsPermissionCheck = { false },
            smsSender = { _, _ -> }
        )
        val noFix = SosLocationSnapshot(hasFix = false, latitude = 0.0, longitude = 0.0)
        val contacts = listOf(EmergencyContact(name = "Alex", phone = "+15550101"))

        val result = noPermDispatcher.dispatchSosSms(
            contacts = contacts,
            location = noFix,
            peakG = 0f,
            speedDropKmh = 0f,
            isTestMode = false
        )

        assertTrue(result.missingSmsPermission)
        assertEquals(0, result.smsSentCount)
        assertEquals("GPS pending", result.coordTag)
        assertFalse(result.smsBody.contains("0.000000"))
        assertTrue(result.smsBody.contains("Location fix unavailable"))
    }

    @Test
    fun crashAlertOverlay_displaysCountdownGpsCoordsAndNonOverlappingActions() {
        var cancelledByButton = false
        var sentSosNow = false
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = 360.dp)) {
                    CrashAlertOverlay(
                        rideState = RideState(
                            isCrashAlertActive = true,
                            crashCountdownSec = 18,
                            crashTotalCountdownSec = 30,
                            crashPeakG = 4.6f,
                            hasLocationFix = true,
                            latitude = 37.7749,
                            longitude = -122.4194
                        ),
                        emergencyContactCount = 2,
                        onCancelByButton = { cancelledByButton = true },
                        onCancelByVoice = {},
                        onSendSosNow = { sentSosNow = true }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("crash_countdown_text", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("crash_countdown_text", useUnmergedTree = true).assertTextEquals("18")
        composeRule.onNodeWithTag("crash_countdown_progress", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("crash_peak_g_badge", useUnmergedTree = true).assertTextEquals("4.6g IMPACT")
        composeRule.onNodeWithTag("crash_gps_coords_text", useUnmergedTree = true).assertTextEquals("GPS: 37.77490, -122.41940")

        val okBtn = composeRule.onNodeWithTag("crash_im_ok_button")
        val sosNowBtn = composeRule.onNodeWithTag("crash_send_sos_now_button")
        okBtn.assertIsDisplayed()
        sosNowBtn.assertIsDisplayed()

        val okRect = okBtn.getBoundsInRoot().let { Rect(it.left.value, it.top.value, it.right.value, it.bottom.value) }
        val sosRect = sosNowBtn.getBoundsInRoot().let { Rect(it.left.value, it.top.value, it.right.value, it.bottom.value) }
        val overlapX = minOf(okRect.right, sosRect.right) - maxOf(okRect.left, sosRect.left)
        val overlapY = minOf(okRect.bottom, sosRect.bottom) - maxOf(okRect.top, sosRect.top)
        assertFalse("Crash action buttons must not overlap", overlapX > 0.5f && overlapY > 0.5f)
        assertTrue("I'M OK height >= 72dp", okRect.bottom - okRect.top >= 71.5f)
        assertTrue("SEND SOS NOW height >= 72dp", sosRect.bottom - sosRect.top >= 71.5f)

        sosNowBtn.performClick()
        assertTrue(sentSosNow)

        okBtn.performClick()
        assertTrue(cancelledByButton)
    }

    @Test
    fun emergencyContactsScreen_allowsManualPhoneNumberEntry() {
        val added = mutableListOf<EmergencyContact>()
        composeRule.setContent {
            RideModeTheme(brightnessMode = BrightnessMode.NIGHT) {
                Box(modifier = Modifier.size(width = 800.dp, height = 420.dp)) {
                    EmergencyContactsScreen(
                        contacts = emptyList(),
                        crashLogs = emptyList(),
                        onAddContact = { added.add(it) },
                        onRemoveContact = {},
                        onBack = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("manual_emergency_contact_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("manual_contact_name_input").performTextInput("Sam Rider")
        composeRule.onNodeWithTag("manual_contact_phone_input").performTextInput("+15559876543")
        composeRule.onNodeWithTag("manual_contact_save_button").performClick()
        composeRule.waitForIdle()

        assertEquals(1, added.size)
        assertEquals("Sam Rider", added.first().name)
        assertEquals("+15559876543", added.first().phone)
    }
}
