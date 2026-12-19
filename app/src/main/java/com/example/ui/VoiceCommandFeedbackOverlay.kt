package com.example.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalRidePalette
import com.example.ui.theme.MonoFontFamily
import com.example.voice.VoiceCommandCategory
import com.example.voice.VoiceCommandUiState
import kotlinx.coroutines.delay

private enum class VoiceOverlayMode {
    HIDDEN,
    LISTENING,
    CONFIRMED
}

/**
 * High-contrast cockpit visual feedback overlay for SpeechRecognizer voice commands.
 *
 * Displays:
 * 1. Live reactive waveform, pulsing mic badge, live partial transcript, and a >=72dp STOP target
 *    while actively listening.
 * 2. Semantic high-contrast command confirmation card (Navigation / Media / Safety / Error)
 *    for 4 seconds after a voice command is recognized, or dismissible with one tap.
 */
@Composable
fun VoiceCommandFeedbackOverlay(
    voiceState: VoiceCommandUiState,
    topClearanceDp: Dp = 14.dp,
    autoDismissMillis: Long = 4_000L,
    onStopListening: () -> Unit = {},
    onDismissConfirmation: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var visibleConfirmationId by remember { mutableStateOf(0L) }
    LaunchedEffect(voiceState.confirmationId, voiceState.confirmedActionLabel) {
        if (voiceState.confirmationId > 0L && voiceState.confirmedActionLabel.isNotBlank()) {
            visibleConfirmationId = voiceState.confirmationId
            if (autoDismissMillis > 0L) {
                delay(autoDismissMillis)
                if (visibleConfirmationId == voiceState.confirmationId) {
                    visibleConfirmationId = 0L
                    onDismissConfirmation()
                }
            }
        } else {
            visibleConfirmationId = 0L
        }
    }

    val showConfirmation = !voiceState.isListening &&
        visibleConfirmationId > 0L &&
        voiceState.confirmedActionLabel.isNotBlank()
    val overlayMode = when {
        voiceState.isListening -> VoiceOverlayMode.LISTENING
        showConfirmation -> VoiceOverlayMode.CONFIRMED
        else -> VoiceOverlayMode.HIDDEN
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(top = topClearanceDp, start = 16.dp, end = 16.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        AnimatedContent(
            targetState = overlayMode,
            transitionSpec = {
                when {
                    targetState == VoiceOverlayMode.HIDDEN ->
                        fadeIn(tween(120)) togetherWith (fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 2 })
                    initialState == VoiceOverlayMode.HIDDEN ->
                        (fadeIn(tween(180)) + slideInVertically(tween(200)) { -it / 2 }) togetherWith fadeOut(tween(120))
                    else ->
                        fadeIn(tween(160)) togetherWith fadeOut(tween(160))
                }
            },
            label = "voice_overlay_mode"
        ) { mode ->
            when (mode) {
                VoiceOverlayMode.HIDDEN -> Spacer(modifier = Modifier.size(0.dp))
                VoiceOverlayMode.LISTENING -> ListeningVoiceCard(
                    voiceState = voiceState,
                    onStopListening = onStopListening
                )
                VoiceOverlayMode.CONFIRMED -> ConfirmedVoiceCard(
                    voiceState = voiceState,
                    onDismiss = {
                        visibleConfirmationId = 0L
                        onDismissConfirmation()
                    }
                )
            }
        }
    }
}

@Composable
private fun ListeningVoiceCard(
    voiceState: VoiceCommandUiState,
    onStopListening: () -> Unit
) {
    val palette = LocalRidePalette.current
    val pulseTransition = rememberInfiniteTransition(label = "voice_hud_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse
        ),
        label = "voice_hud_alpha"
    )

    val cardBrush = Brush.horizontalGradient(
        colors = listOf(
            palette.tarmac.copy(alpha = 0.97f),
            palette.kerbElevated.copy(alpha = 0.96f)
        )
    )

    Surface(
        color = Color.Transparent,
        border = BorderStroke(3.dp, palette.sodium.copy(alpha = pulseAlpha)),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .widthIn(min = 340.dp, max = 560.dp)
            .fillMaxWidth(0.76f)
            .clip(RoundedCornerShape(22.dp))
            .background(cardBrush)
            .testTag("voice_listening_overlay")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(palette.sodium.copy(alpha = 0.18f + 0.16f * pulseAlpha))
            ) {
                Icon(
                    imageVector = Icons.Default.Mic,
                    contentDescription = "Voice recognition listening",
                    tint = palette.sodium,
                    modifier = Modifier.size(30.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (voiceState.handsFreeEnabled) "HANDS-FREE LISTENING" else "LISTENING...",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = palette.sodium,
                        maxLines = 1
                    )
                    VoiceLevelBars(
                        level = voiceState.audioLevel,
                        pulse = pulseAlpha,
                        barColor = palette.reflector
                    )
                }
                Text(
                    text = if (voiceState.lastTranscript.isNotBlank()) {
                        "\"${voiceState.lastTranscript}\""
                    } else {
                        "Try: Navigate home • Play music • Next track • Pause"
                    },
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                    color = palette.laneWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Button(
                onClick = onStopListening,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.kerb,
                    contentColor = palette.laneWhite
                ),
                border = BorderStroke(1.5.dp, palette.hairline),
                contentPadding = PaddingValues(horizontal = 12.dp),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .height(72.dp)
                    .widthIn(min = 72.dp)
                    .testTag("voice_overlay_stop_button")
            ) {
                Icon(Icons.Default.Close, contentDescription = "Stop listening", modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(4.dp))
                Text("STOP", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun ConfirmedVoiceCard(
    voiceState: VoiceCommandUiState,
    onDismiss: () -> Unit
) {
    val palette = LocalRidePalette.current
    val accent = when {
        voiceState.confirmedIsError || voiceState.confirmedCategory == VoiceCommandCategory.ERROR -> palette.brake
        voiceState.confirmedCategory == VoiceCommandCategory.NAVIGATION -> palette.sodium
        voiceState.confirmedCategory == VoiceCommandCategory.MEDIA -> palette.reflector
        voiceState.confirmedCategory == VoiceCommandCategory.SAFETY -> palette.brake
        else -> palette.laneWhite
    }
    val categoryTag = when {
        voiceState.confirmedIsError || voiceState.confirmedCategory == VoiceCommandCategory.ERROR -> "VOICE NOT RECOGNIZED"
        voiceState.confirmedCategory == VoiceCommandCategory.NAVIGATION -> "NAVIGATION COMMAND CONFIRMED"
        voiceState.confirmedCategory == VoiceCommandCategory.MEDIA -> "MEDIA COMMAND CONFIRMED"
        voiceState.confirmedCategory == VoiceCommandCategory.SAFETY -> "SAFETY COMMAND CONFIRMED"
        else -> "VOICE COMMAND CONFIRMED"
    }
    val icon = when {
        voiceState.confirmedIsError || voiceState.confirmedCategory == VoiceCommandCategory.ERROR -> Icons.Default.Warning
        voiceState.confirmedCategory == VoiceCommandCategory.NAVIGATION -> Icons.Default.Navigation
        voiceState.confirmedCategory == VoiceCommandCategory.MEDIA -> Icons.Default.MusicNote
        voiceState.confirmedCategory == VoiceCommandCategory.SAFETY -> Icons.Default.Warning
        else -> Icons.Default.CheckCircle
    }

    val cardBrush = Brush.horizontalGradient(
        colors = listOf(
            accent.copy(alpha = 0.24f),
            palette.tarmac.copy(alpha = 0.97f)
        )
    )

    Surface(
        onClick = onDismiss,
        color = Color.Transparent,
        border = BorderStroke(3.dp, accent),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier
            .widthIn(min = 340.dp, max = 560.dp)
            .fillMaxWidth(0.76f)
            .clip(RoundedCornerShape(22.dp))
            .background(cardBrush)
            .testTag("voice_confirmation_overlay")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                color = accent,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = icon,
                        contentDescription = categoryTag,
                        tint = if (accent == palette.brake) palette.laneWhite else palette.tarmac,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = categoryTag,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold
                    ),
                    color = accent,
                    maxLines = 1
                )
                Text(
                    text = voiceState.confirmedActionLabel,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 21.sp,
                        lineHeight = 25.sp
                    ),
                    color = palette.laneWhite,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("voice_confirmation_label")
                )
                if (voiceState.confirmedTranscript.isNotBlank()) {
                    Text(
                        text = "\"${voiceState.confirmedTranscript}\"",
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                        color = palette.dust,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("voice_confirmation_transcript")
                    )
                }
            }

            Icon(
                imageVector = if (voiceState.confirmedIsError) Icons.Default.Close else Icons.Default.CheckCircle,
                contentDescription = "Dismiss confirmation",
                tint = accent,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun VoiceLevelBars(
    level: Float,
    pulse: Float,
    barColor: Color
) {
    val heights = listOf(0.45f, 0.8f, 1.0f, 0.72f, 0.5f)
    Row(
        modifier = Modifier.height(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        heights.forEach { weight ->
            val hFraction = (0.25f + 0.75f * level.coerceIn(0.15f, 1f) * weight * pulse).coerceIn(0.2f, 1f)
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight(hFraction)
                    .clip(RoundedCornerShape(2.dp))
                    .background(barColor)
            )
        }
    }
}
