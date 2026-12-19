package com.example.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.ride.RideState
import com.example.ui.theme.LocalRidePalette
import java.util.Locale

@Composable
fun CrashAlertOverlay(
    rideState: RideState,
    emergencyContactCount: Int = 0,
    onCancelByButton: () -> Unit,
    onCancelByVoice: () -> Unit,
    onSendSosNow: () -> Unit = {}
) {
    val palette = LocalRidePalette.current
    val context = LocalContext.current
    val density = LocalDensity.current
    var containerPx by remember { mutableStateOf(IntSize.Zero) }
    val heightDp = if (containerPx.height > 0) with(density) { containerPx.height.toDp() } else 400.dp
    val isCompactHeight = heightDp < 440.dp

    val hasSmsPermission = remember(rideState.isCrashAlertActive) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

    // Hands-free voice cancellation listener: "Crash detected. Say 'I'm OK' to cancel."
    DisposableEffect(rideState.isCrashAlertActive) {
        var recognizer: SpeechRecognizer? = null
        val canRecord = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (rideState.isCrashAlertActive && canRecord && SpeechRecognizer.isRecognitionAvailable(context)) {
            runCatching {
                recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                fun startListening() {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                        )
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    }
                    recognizer?.startListening(intent)
                }

                recognizer?.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit
                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit

                    override fun onError(error: Int) {
                        if (rideState.isCrashAlertActive) {
                            runCatching { startListening() }
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val matches = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            .orEmpty()
                        val cancelled = matches.any { phrase ->
                            val lower = phrase.lowercase(Locale.US)
                            lower.contains("ok") || lower.contains("okay") || lower.contains("cancel")
                        }
                        if (cancelled) {
                            onCancelByVoice()
                        } else if (rideState.isCrashAlertActive) {
                            runCatching { startListening() }
                        }
                    }
                })
                startListening()
            }
        }

        onDispose {
            runCatching { recognizer?.destroy() }
        }
    }

    val totalSec = rideState.crashTotalCountdownSec.coerceAtLeast(1)
    val remainingFraction = (rideState.crashCountdownSec.toFloat() / totalSec.toFloat()).coerceIn(0f, 1f)
    val validCoords = rideState.hasLocationFix && !(rideState.latitude == 0.0 && rideState.longitude == 0.0)
    val gpsPreviewText = if (validCoords) {
        String.format(Locale.US, "GPS: %.5f, %.5f", rideState.latitude, rideState.longitude)
    } else {
        "GPS: Acquiring coordinates..."
    }
    val recipientSummary = when {
        rideState.crashIsTestMode -> "Test mode — no SMS or call will be sent"
        emergencyContactCount == 0 -> "No emergency contacts saved (Setup -> Emergency SOS)"
        !hasSmsPermission -> "SMS permission missing — open Setup -> Crash Detection"
        else -> "Auto SOS SMS -> $emergencyContactCount emergency contact(s)"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.brake)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .onSizeChanged { containerPx = it }
            .padding(horizontal = 20.dp, vertical = if (isCompactHeight) 14.dp else 24.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Crash detected",
                    tint = palette.laneWhite,
                    modifier = Modifier.size(if (isCompactHeight) 34.dp else 44.dp)
                )
                Text(
                    text = if (rideState.crashIsTestMode) "TEST CRASH ALERT" else "CRASH DETECTED",
                    style = if (isCompactHeight) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge,
                    color = palette.laneWhite,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (rideState.crashPeakG > 0f) {
                    Surface(color = palette.tarmac.copy(alpha = 0.85f), shape = RoundedCornerShape(12.dp)) {
                        Text(
                            text = String.format(Locale.US, "%.1fg IMPACT", rideState.crashPeakG),
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.laneWhite,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("crash_peak_g_badge")
                        )
                    }
                }
                if (rideState.crashIsTestMode) {
                    Surface(color = palette.tarmac, shape = RoundedCornerShape(12.dp)) {
                        Text(
                            text = "NO REAL SMS/CALL",
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.sodium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Countdown & GPS coordinates panel
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 6.dp else 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "${rideState.crashCountdownSec}",
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = if (isCompactHeight) 76.sp else 110.sp,
                        lineHeight = if (isCompactHeight) 76.sp else 110.sp
                    ),
                    color = palette.laneWhite,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("crash_countdown_text")
                )
                Text(
                    text = "s",
                    style = MaterialTheme.typography.headlineLarge,
                    color = palette.laneWhite.copy(alpha = 0.85f),
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 4.dp, bottom = if (isCompactHeight) 10.dp else 16.dp)
                )
            }

            LinearProgressIndicator(
                progress = { remainingFraction },
                color = palette.laneWhite,
                trackColor = palette.tarmac.copy(alpha = 0.35f),
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .testTag("crash_countdown_progress")
            )

            Text(
                text = "Sending SOS SMS & calling primary contact. Say \"I'm OK\" to cancel.",
                style = if (isCompactHeight) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                color = palette.laneWhite,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = palette.tarmac.copy(alpha = 0.3f),
                    border = BorderStroke(1.dp, palette.laneWhite.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = "GPS coordinates",
                            tint = palette.laneWhite,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = gpsPreviewText,
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.laneWhite,
                            modifier = Modifier.testTag("crash_gps_coords_text")
                        )
                    }
                }

                Surface(
                    color = palette.tarmac.copy(alpha = 0.3f),
                    border = BorderStroke(1.dp, palette.laneWhite.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Sms,
                            contentDescription = "SOS recipients",
                            tint = palette.laneWhite,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = recipientSummary,
                            style = MaterialTheme.typography.labelLarge,
                            color = palette.laneWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("crash_recipients_text")
                        )
                    }
                }
            }
        }

        // Action row: massive I'M OK button + immediate SEND SOS NOW option
        val actionHeight = if (isCompactHeight) 96.dp else 132.dp
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Button(
                onClick = onCancelByButton,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.reflector,
                    contentColor = palette.tarmac
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .weight(0.65f)
                    .height(actionHeight)
                    .testTag("crash_im_ok_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "I am OK, cancel crash alert",
                    modifier = Modifier.size(if (isCompactHeight) 38.dp else 48.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "I'M OK",
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontSize = if (isCompactHeight) 34.sp else 44.sp
                    ),
                    fontWeight = FontWeight.Bold
                )
            }

            Button(
                onClick = onSendSosNow,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.tarmac,
                    contentColor = palette.laneWhite
                ),
                border = BorderStroke(2.dp, palette.laneWhite),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .weight(0.35f)
                    .height(actionHeight)
                    .testTag("crash_send_sos_now_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send SOS immediately",
                    tint = palette.sodium,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "SEND SOS NOW",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
