package com.example.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.RideSettings
import com.example.data.SpeedUnit
import com.example.music.ExternalNowPlaying
import com.example.music.MusicPlaybackState
import com.example.nav.NavState
import com.example.ride.RidePhase
import com.example.ride.RideState
import com.example.ui.theme.DisplayFontFamily
import com.example.ui.theme.LocalRidePalette
import com.example.voice.VoiceCommandUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun DashboardScreen(
    rideState: RideState,
    navState: NavState,
    settings: RideSettings,
    musicPlayback: MusicPlaybackState,
    externalNowPlaying: ExternalNowPlaying? = null,
    voiceState: VoiceCommandUiState,
    isBatteryExempt: Boolean,
    onToggleRide: () -> Unit,
    onTriggerVoiceCommand: () -> Unit,
    onOpenMaps: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenCalls: () -> Unit,
    onOpenTrips: () -> Unit,
    onOpenSettings: () -> Unit,
    onSosConfirmed: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onRefreshStatuses: () -> Unit,
    onOpenCompletedTrip: (Long) -> Unit = {},
    onDismissCompletedTrip: () -> Unit = {}
) {
    val palette = LocalRidePalette.current
    val context = LocalContext.current

    val speedNumeric = remember(rideState.speedMps, settings.speedUnit) {
        if (settings.speedUnit == SpeedUnit.KMH) rideState.speedKmh else rideState.speedMph
    }
    val speedDisplay = remember(speedNumeric) {
        speedNumeric.toInt().coerceAtLeast(0).toString()
    }
    val maxGaugeSpeed = if (settings.speedUnit == SpeedUnit.KMH) 180f else 110f
    val speedFraction = (speedNumeric / maxGaugeSpeed).coerceIn(0f, 1f)
    val isOverspeed = rideState.isExceedingSpeedLimit(settings)
    val effectiveLimitDisplay = rideState.effectiveSpeedLimitDisplay(settings)
    val hasRoadSpeedLimit = rideState.hasRoadSpeedLimit()

    val distDisplay = remember(rideState.distanceKm, settings.speedUnit) {
        val d = if (settings.speedUnit == SpeedUnit.KMH) rideState.distanceKm else rideState.distanceKm * 0.621371
        String.format(Locale.US, "%.1f %s", d, if (settings.speedUnit == SpeedUnit.KMH) "km" else "mi")
    }
    val serviceDueDisplay = remember(settings.serviceDueInKm, settings.speedUnit) {
        val d = if (settings.speedUnit == SpeedUnit.KMH) settings.serviceDueInKm else settings.serviceDueInKm * 0.621371
        val unit = if (settings.speedUnit == SpeedUnit.KMH) "km" else "mi"
        "Service in ${d.toInt()} $unit"
    }

    // Swipe-to-dismiss state for active navigation notification banner
    var navBannerDismissed by remember { mutableStateOf(false) }
    LaunchedEffect(navState.isNavigating, navState.destinationName) {
        if (navState.isNavigating) {
            navBannerDismissed = false
        }
    }

    // Subtle visual pulse animation while voice command listener is active
    val infiniteTransition = rememberInfiniteTransition(label = "voice_pulse")
    val voicePulse by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650),
            repeatMode = RepeatMode.Reverse
        ),
        label = "voice_pulse_alpha"
    )

    // Unified mini-player info: local playback if active, otherwise active Spotify/YTM external session
    val miniTitle: String
    val miniSubtitle: String
    val miniPlaying: Boolean
    if (musicPlayback.isPlaying || (externalNowPlaying == null && musicPlayback.queueCount > 0)) {
        miniTitle = musicPlayback.currentTitle
        miniSubtitle = musicPlayback.currentArtist
        miniPlaying = musicPlayback.isPlaying
    } else if (externalNowPlaying != null) {
        miniTitle = externalNowPlaying.title
        miniSubtitle = "${externalNowPlaying.appName} • ${externalNowPlaying.artist}"
        miniPlaying = externalNowPlaying.isPlaying
    } else {
        miniTitle = musicPlayback.currentTitle
        miniSubtitle = musicPlayback.currentArtist
        miniPlaying = musicPlayback.isPlaying
    }

    LaunchedEffect(Unit) {
        onRefreshStatuses()
    }

    val density = LocalDensity.current
    val windowContainerSize = LocalWindowInfo.current.containerSize
    var containerPxSize by remember { mutableStateOf(IntSize.Zero) }
    val activePxSize = if (containerPxSize.width > 0 && containerPxSize.height > 0) {
        containerPxSize
    } else {
        windowContainerSize
    }
    val maxWidth = if (activePxSize.width > 0) with(density) { activePxSize.width.toDp() } else 800.dp
    val maxHeight = if (activePxSize.height > 0) with(density) { activePxSize.height.toDp() } else 360.dp

    val leftScrollState = rememberScrollState()
    val rightScrollState = rememberScrollState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.tarmac)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .onSizeChanged { containerPxSize = it }
    ) {
        val compactHeight = maxHeight < 460.dp
        val outerPad = if (compactHeight) 10.dp else 16.dp
        val colGap = if (compactHeight) 10.dp else 16.dp
        val innerHeight = (maxHeight - outerPad * 2).coerceAtLeast(0.dp)
        val innerWidth = (maxWidth - outerPad * 2).coerceAtLeast(0.dp)

        val leftGap = if (compactHeight) 6.dp else 12.dp
        val showVoiceBanner = voiceState.isListening || voiceState.lastTranscript.isNotBlank()
        val showNavBanner = navState.isNavigating && !navBannerDismissed
        val showCompletedRideBanner = !rideState.isRiding && rideState.lastCompletedTripId != null && !showNavBanner
        val showMiddleStrip = showNavBanner || showCompletedRideBanner || !isBatteryExempt
        val telemetryMinHeight = if (compactHeight) 172.dp else 284.dp
        val middleStripHeight = if (compactHeight) 72.dp else 84.dp
        val miniPlayerHeight = if (compactHeight) 76.dp else 88.dp
        val voiceBannerHeight = 42.dp

        val minLeftRequired = telemetryMinHeight +
            leftGap + miniPlayerHeight +
            (if (showVoiceBanner) voiceBannerHeight + leftGap else 0.dp) +
            (if (showMiddleStrip) middleStripHeight + leftGap else 0.dp)
        val canFitLeftWithoutScroll = innerHeight >= minLeftRequired

        val rightGap = if (compactHeight) 10.dp else 14.dp
        val minRightRequired = (if (rideState.sosDispatchedBanner != null) 56.dp + rightGap else 0.dp) +
            72.dp * 3 + rightGap * 2
        val canFitRightWithoutScroll = innerHeight >= minRightRequired

        val actionButtonHeight = if (compactHeight) 72.dp else 84.dp
        val actionTextSize = if (innerWidth < 760.dp) 15.sp else 18.sp
        val tileEstWidth = (((innerWidth - colGap) * 0.52f) - rightGap) / 2f
        val tileEstHeight = if (canFitRightWithoutScroll) {
            val sosReserve = if (rideState.sosDispatchedBanner != null) 56.dp + rightGap else 0.dp
            (innerHeight - sosReserve - rightGap * 2) / 3f
        } else {
            84.dp
        }
        val tileUseHorizontal = tileEstHeight < 126.dp
        val tileTitleSize = if (tileEstWidth < 175.dp) 18.sp else 21.sp

        val statusBadgeText = when {
            rideState.isRiding && rideState.startedAuto -> "REC AUTO • ${rideState.loggedPointCount} PTS"
            rideState.isRiding -> "REC • ${rideState.loggedPointCount} PTS"
            rideState.ridePhase == RidePhase.PENDING_AUTO -> "DETECTING MOTION..."
            else -> "STANDBY"
        }
        val statusBadgeColor = when {
            rideState.isRiding -> palette.reflector
            rideState.ridePhase == RidePhase.PENDING_AUTO -> palette.sodium
            else -> palette.dust
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPad),
            horizontalArrangement = Arrangement.spacedBy(colGap)
        ) {
            // LEFT COLUMN: Canvas Speedometer Gauge + Ride Toggle + Voice Command + Nav/Battery + Mini-Player
            Column(
                modifier = Modifier
                    .weight(0.48f)
                    .fillMaxHeight()
                    .verticalScroll(leftScrollState, enabled = !canFitLeftWithoutScroll),
                verticalArrangement = Arrangement.spacedBy(leftGap)
            ) {
                Surface(
                    color = palette.kerb,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(
                        width = if (isOverspeed || rideState.isRiding) 2.dp else 1.dp,
                        color = when {
                            isOverspeed -> palette.brake
                            rideState.isRiding -> palette.reflector
                            else -> palette.hairline
                        }
                    ),
                    modifier = if (canFitLeftWithoutScroll) {
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .heightIn(min = telemetryMinHeight)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .height(telemetryMinHeight)
                    }
                ) {
                    if (compactHeight) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    if (rideState.isRiding) {
                                        Icon(
                                            imageVector = Icons.Default.FiberManualRecord,
                                            contentDescription = "Recording active",
                                            tint = palette.brake,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                    Text(
                                        text = statusBadgeText,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = statusBadgeColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.testTag("dashboard_ride_status")
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = serviceDueDisplay,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (settings.serviceDueInKm < 300.0) palette.sodium else palette.dust,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // High-contrast Canvas Speedometer Arc + Digital Readout
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    val speedSize = if (innerHeight < 350.dp) 46.sp else 54.sp
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(width = 112.dp, height = 74.dp)
                                            .testTag("dashboard_speed_gauge")
                                    ) {
                                        SpeedometerArcGauge(
                                            progress = speedFraction,
                                            isOverspeed = isOverspeed,
                                            trackColor = palette.kerbElevated,
                                            normalColor = palette.reflector,
                                            warnColor = palette.sodium,
                                            dangerColor = palette.brake,
                                            tickColor = palette.dust.copy(alpha = 0.45f),
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        Text(
                                            text = speedDisplay,
                                            style = MaterialTheme.typography.displayLarge.copy(
                                                fontFamily = DisplayFontFamily,
                                                fontSize = speedSize,
                                                lineHeight = speedSize
                                            ),
                                            color = if (isOverspeed) palette.brake else palette.laneWhite,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier
                                                .padding(top = 8.dp)
                                                .testTag("dashboard_speed_text")
                                        )
                                    }
                                    Text(
                                        text = settings.speedUnit.label,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = palette.sodium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    RoadSpeedLimitSign(
                                        limitValue = effectiveLimitDisplay,
                                        isRoadSign = hasRoadSpeedLimit,
                                        isOverspeed = isOverspeed,
                                        unit = settings.speedUnit,
                                        sizeDp = 50,
                                        testTagName = "dashboard_speed_limit_sign"
                                    )
                                }

                                Column(
                                    horizontalAlignment = Alignment.End,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text("TRIP", style = MaterialTheme.typography.labelMedium, color = palette.dust)
                                        Text(
                                            text = distDisplay,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = palette.laneWhite,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text("TIME", style = MaterialTheme.typography.labelMedium, color = palette.dust)
                                        Text(
                                            text = formatElapsed(rideState.elapsedSec),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = palette.laneWhite,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onToggleRide,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (rideState.isRiding) palette.brake else palette.reflector,
                                        contentColor = if (rideState.isRiding) palette.laneWhite else palette.tarmac
                                    ),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .weight(1.25f)
                                        .height(actionButtonHeight)
                                        .testTag("ride_toggle_button")
                                ) {
                                    Icon(
                                        imageVector = if (rideState.isRiding) Icons.Default.Stop else Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (rideState.isRiding) "END RIDE" else "START RIDE",
                                        style = MaterialTheme.typography.titleLarge.copy(fontSize = actionTextSize),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                val voiceBorderColor = if (voiceState.isListening) {
                                    palette.sodium.copy(alpha = voicePulse)
                                } else {
                                    palette.sodium
                                }
                                Button(
                                    onClick = onTriggerVoiceCommand,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (voiceState.isListening) {
                                            palette.sodium.copy(alpha = 0.85f + 0.15f * voicePulse)
                                        } else {
                                            palette.kerbElevated
                                        },
                                        contentColor = if (voiceState.isListening) palette.tarmac else palette.sodium
                                    ),
                                    border = BorderStroke(if (voiceState.isListening) 3.dp else 2.dp, voiceBorderColor),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(actionButtonHeight)
                                        .testTag("voice_command_button")
                                ) {
                                    if (voiceState.isListening) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(palette.brake.copy(alpha = voicePulse))
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Icon(
                                        imageVector = if (voiceState.isListening) Icons.Default.GraphicEq else Icons.Default.Mic,
                                        contentDescription = "Voice Command",
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (voiceState.isListening) "LISTENING" else "VOICE",
                                        style = MaterialTheme.typography.titleLarge.copy(fontSize = actionTextSize),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (rideState.isRiding) {
                                        Icon(
                                            imageVector = Icons.Default.FiberManualRecord,
                                            contentDescription = "Recording active",
                                            tint = palette.brake,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Text(
                                        text = statusBadgeText,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = statusBadgeColor,
                                        modifier = Modifier.testTag("dashboard_ride_status")
                                    )
                                }
                                Text(
                                    text = serviceDueDisplay,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (settings.serviceDueInKm < 300.0) palette.sodium else palette.dust,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(width = 176.dp, height = 114.dp)
                                        .testTag("dashboard_speed_gauge")
                                ) {
                                    SpeedometerArcGauge(
                                        progress = speedFraction,
                                        isOverspeed = isOverspeed,
                                        trackColor = palette.kerbElevated,
                                        normalColor = palette.reflector,
                                        warnColor = palette.sodium,
                                        dangerColor = palette.brake,
                                        tickColor = palette.dust.copy(alpha = 0.45f),
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Text(
                                        text = speedDisplay,
                                        style = MaterialTheme.typography.displayLarge.copy(fontSize = 72.sp, lineHeight = 72.sp),
                                        color = if (isOverspeed) palette.brake else palette.laneWhite,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .padding(top = 14.dp)
                                            .testTag("dashboard_speed_text")
                                    )
                                }
                                Text(
                                    text = settings.speedUnit.label,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = palette.sodium
                                )
                                RoadSpeedLimitSign(
                                    limitValue = effectiveLimitDisplay,
                                    isRoadSign = hasRoadSpeedLimit,
                                    isOverspeed = isOverspeed,
                                    unit = settings.speedUnit,
                                    sizeDp = 64,
                                    testTagName = "dashboard_speed_limit_sign"
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("TRIP", style = MaterialTheme.typography.labelMedium, color = palette.dust)
                                    Text(distDisplay, style = MaterialTheme.typography.titleLarge, color = palette.laneWhite)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("TIME", style = MaterialTheme.typography.labelMedium, color = palette.dust)
                                    Text(
                                        formatElapsed(rideState.elapsedSec),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = palette.laneWhite
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Button(
                                    onClick = onToggleRide,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (rideState.isRiding) palette.brake else palette.reflector,
                                        contentColor = if (rideState.isRiding) palette.laneWhite else palette.tarmac
                                    ),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .weight(1.25f)
                                        .height(actionButtonHeight)
                                        .testTag("ride_toggle_button")
                                ) {
                                    Icon(
                                        imageVector = if (rideState.isRiding) Icons.Default.Stop else Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (rideState.isRiding) "END RIDE" else "START RIDE",
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                val voiceBorderColor = if (voiceState.isListening) {
                                    palette.sodium.copy(alpha = voicePulse)
                                } else {
                                    palette.sodium
                                }
                                Button(
                                    onClick = onTriggerVoiceCommand,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (voiceState.isListening) {
                                            palette.sodium.copy(alpha = 0.85f + 0.15f * voicePulse)
                                        } else {
                                            palette.kerbElevated
                                        },
                                        contentColor = if (voiceState.isListening) palette.tarmac else palette.sodium
                                    ),
                                    border = BorderStroke(if (voiceState.isListening) 3.dp else 2.dp, voiceBorderColor),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(actionButtonHeight)
                                        .testTag("voice_command_button")
                                ) {
                                    if (voiceState.isListening) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(palette.brake.copy(alpha = voicePulse))
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Icon(
                                        imageVector = if (voiceState.isListening) Icons.Default.GraphicEq else Icons.Default.Mic,
                                        contentDescription = "Voice Command",
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (voiceState.isListening) "LISTENING" else "VOICE",
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                if (showVoiceBanner) {
                    Surface(
                        color = if (voiceState.isListening) palette.sodium.copy(alpha = 0.18f + 0.12f * voicePulse) else palette.kerbElevated,
                        border = BorderStroke(1.dp, palette.sodium),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(voiceBannerHeight)
                            .testTag("dashboard_voice_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (voiceState.isListening) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(palette.sodium.copy(alpha = voicePulse))
                                )
                            }
                            Text(
                                text = voiceState.statusBanner,
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.laneWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (showNavBanner) {
                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            if (value != SwipeToDismissBoxValue.Settled) {
                                navBannerDismissed = true
                                true
                            } else {
                                false
                            }
                        }
                    )
                    SwipeToDismissBox(
                        state = dismissState,
                        backgroundContent = {},
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(middleStripHeight)
                    ) {
                        Surface(
                            onClick = onOpenMaps,
                            color = palette.sodium,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("dashboard_nav_pill")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Default.Navigation,
                                    contentDescription = "Active route",
                                    tint = palette.tarmac,
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = "${navState.distanceToTurnMeters}m • ${navState.nextInstruction}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.tarmac,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = navState.eta,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.tarmac,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                } else if (showCompletedRideBanner) {
                    val completedId = rideState.lastCompletedTripId
                    val dismissExportState = rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            if (value != SwipeToDismissBoxValue.Settled) {
                                onDismissCompletedTrip()
                                true
                            } else {
                                false
                            }
                        }
                    )
                    SwipeToDismissBox(
                        state = dismissExportState,
                        backgroundContent = {},
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(middleStripHeight)
                    ) {
                        Surface(
                            onClick = { completedId?.let(onOpenCompletedTrip) },
                            color = palette.reflector,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("dashboard_export_gpx_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Default.History,
                                    contentDescription = "Ride saved",
                                    tint = palette.tarmac,
                                    modifier = Modifier.size(28.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "RIDE SAVED • EXPORT GPX",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = palette.tarmac,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = rideState.lastCompletedTripSummary ?: "Tap to view track & save GPX",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.tarmac.copy(alpha = 0.8f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                } else if (!isBatteryExempt) {
                    Surface(
                        onClick = {
                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        color = palette.kerbElevated,
                        border = BorderStroke(1.dp, palette.sodium),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(middleStripHeight)
                            .testTag("battery_exempt_button")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Default.BatteryAlert,
                                contentDescription = "Battery",
                                tint = palette.sodium,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = "Keep GPS & crash alerts alive in background — Tap to allow",
                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp, lineHeight = 18.sp),
                                color = palette.laneWhite,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Glove-friendly Mini-player strip (>=72dp transport targets)
                Surface(
                    color = palette.kerb,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(miniPlayerHeight)
                ) {
                    val miniBtnSize = if (compactHeight) 72.dp else 76.dp
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = "Music",
                            tint = palette.sodium,
                            modifier = Modifier.size(26.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = miniTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.laneWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = miniSubtitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.dust,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = onTogglePlayPause,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.sodium,
                                contentColor = palette.tarmac
                            ),
                            contentPadding = PaddingValues(0.dp),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .size(width = miniBtnSize, height = 72.dp)
                                .testTag("mini_player_play_pause")
                        ) {
                            Icon(
                                imageVector = if (miniPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (miniPlaying) "Pause" else "Play",
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Button(
                            onClick = onSkipNext,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.kerbElevated,
                                contentColor = palette.laneWhite
                            ),
                            contentPadding = PaddingValues(0.dp),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .size(width = miniBtnSize, height = 72.dp)
                                .testTag("mini_player_next")
                        ) {
                            Icon(
                                Icons.Default.SkipNext,
                                contentDescription = "Next track",
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                }
            }

            // RIGHT COLUMN: 2x3 Glove-friendly Cockpit Tiles
            Column(
                modifier = Modifier
                    .weight(0.52f)
                    .fillMaxHeight()
                    .verticalScroll(rightScrollState, enabled = !canFitRightWithoutScroll),
                verticalArrangement = Arrangement.spacedBy(rightGap)
            ) {
                rideState.sosDispatchedBanner?.let { banner ->
                    Surface(
                        color = palette.brake,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sos_dispatched_banner")
                    ) {
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.laneWhite,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }

                val tileRowModifier = if (canFitRightWithoutScroll) {
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .heightIn(min = 72.dp)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .height(84.dp)
                }

                Row(
                    modifier = tileRowModifier,
                    horizontalArrangement = Arrangement.spacedBy(rightGap)
                ) {
                    CockpitTile(
                        title = "MAPS",
                        subtitle = if (navState.isNavigating) navState.eta else "NAVIGATE",
                        icon = Icons.Default.Map,
                        accent = palette.sodium,
                        tag = "tile_maps",
                        useHorizontal = tileUseHorizontal,
                        titleFontSize = tileTitleSize,
                        onClick = onOpenMaps,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    CockpitTile(
                        title = "MUSIC",
                        subtitle = if (miniPlaying) "PLAYING" else "AUDIO",
                        icon = Icons.Default.MusicNote,
                        accent = palette.reflector,
                        tag = "tile_music",
                        useHorizontal = tileUseHorizontal,
                        titleFontSize = tileTitleSize,
                        onClick = onOpenMusic,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }

                Row(
                    modifier = tileRowModifier,
                    horizontalArrangement = Arrangement.spacedBy(rightGap)
                ) {
                    CockpitTile(
                        title = "CALLS",
                        subtitle = "HANDS-FREE",
                        icon = Icons.Default.Call,
                        accent = palette.laneWhite,
                        tag = "tile_calls",
                        useHorizontal = tileUseHorizontal,
                        titleFontSize = tileTitleSize,
                        onClick = onOpenCalls,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    CockpitTile(
                        title = "TRIPS",
                        subtitle = "HISTORY & GPX",
                        icon = Icons.Default.History,
                        accent = palette.sodium,
                        tag = "tile_trips",
                        useHorizontal = tileUseHorizontal,
                        titleFontSize = tileTitleSize,
                        onClick = onOpenTrips,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }

                Row(
                    modifier = tileRowModifier,
                    horizontalArrangement = Arrangement.spacedBy(rightGap)
                ) {
                    CockpitTile(
                        title = "SETUP",
                        subtitle = "${settings.speedUnit.label} • ${settings.brightnessMode.label}",
                        icon = Icons.Default.Settings,
                        accent = palette.dust,
                        tag = "tile_settings",
                        useHorizontal = tileUseHorizontal,
                        titleFontSize = tileTitleSize,
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )

                    HoldToConfirmSosTile(
                        coordsHint = if (rideState.hasLocationFix) {
                            String.format(Locale.US, "%.3f, %.3f", rideState.latitude, rideState.longitude)
                        } else {
                            "HOLD 3 SEC"
                        },
                        useHorizontal = tileUseHorizontal,
                        titleFontSize = tileTitleSize,
                        onConfirmed = onSosConfirmed,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedometerArcGauge(
    progress: Float,
    isOverspeed: Boolean,
    trackColor: Color,
    normalColor: Color,
    warnColor: Color,
    dangerColor: Color,
    tickColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val strokePx = size.minDimension * 0.11f
        val diameter = (size.minDimension - strokePx).coerceAtLeast(10f)
        val topLeft = Offset((size.width - diameter) / 2f, strokePx / 2f)
        val arcSize = Size(diameter, diameter)
        val startAngle = 155f
        val sweepTotal = 230f

        drawArc(
            color = trackColor,
            startAngle = startAngle,
            sweepAngle = sweepTotal,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round)
        )

        val activeColor = when {
            isOverspeed || progress > 0.78f -> dangerColor
            progress > 0.50f -> warnColor
            else -> normalColor
        }
        if (progress > 0.01f) {
            drawArc(
                color = activeColor,
                startAngle = startAngle,
                sweepAngle = sweepTotal * progress,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }

        // Radial tick marks inside arc
        val cx = topLeft.x + diameter / 2f
        val cy = topLeft.y + diameter / 2f
        val outerR = diameter / 2f - strokePx * 0.85f
        val innerR = outerR - strokePx * 0.55f
        for (step in 0..8) {
            val angleDeg = startAngle + (sweepTotal / 8f) * step
            val rad = Math.toRadians(angleDeg.toDouble())
            val p1 = Offset(cx + (innerR * cos(rad)).toFloat(), cy + (innerR * sin(rad)).toFloat())
            val p2 = Offset(cx + (outerR * cos(rad)).toFloat(), cy + (outerR * sin(rad)).toFloat())
            drawLine(color = tickColor, start = p1, end = p2, strokeWidth = 2f)
        }
    }
}

@Composable
private fun CockpitTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    tag: String,
    useHorizontal: Boolean,
    titleFontSize: TextUnit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current
    Surface(
        onClick = onClick,
        color = palette.kerb,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, palette.hairline),
        modifier = modifier
            .heightIn(min = 72.dp)
            .testTag(tag)
    ) {
        if (useHorizontal) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(32.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = titleFontSize,
                            lineHeight = 24.sp
                        ),
                        color = palette.laneWhite,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.dust,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(40.dp)
                )
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.laneWhite,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.dust,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun HoldToConfirmSosTile(
    coordsHint: String,
    useHorizontal: Boolean,
    titleFontSize: TextUnit,
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current
    val scope = rememberCoroutineScope()
    var holdProgress by remember { mutableFloatStateOf(0f) }
    var isHolding by remember { mutableStateOf(false) }

    Surface(
        color = palette.brake.copy(alpha = 0.18f),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(2.dp, palette.brake),
        modifier = modifier
            .heightIn(min = 72.dp)
            .clip(RoundedCornerShape(20.dp))
            .testTag("tile_sos")
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        isHolding = true
                        val job = scope.launch {
                            val steps = 30
                            for (i in 1..steps) {
                                delay(100L)
                                holdProgress = i / steps.toFloat()
                            }
                            isHolding = false
                            holdProgress = 0f
                            onConfirmed()
                        }
                        tryAwaitRelease()
                        if (job.isActive) {
                            job.cancel()
                        }
                        isHolding = false
                        holdProgress = 0f
                    }
                )
            }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (useHorizontal) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "Hold 3 seconds for SOS",
                        tint = palette.brake,
                        modifier = Modifier.size(32.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = if (isHolding) "HOLDING..." else "HOLD SOS",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontSize = titleFontSize,
                                lineHeight = 24.sp
                            ),
                            color = palette.brake,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = coordsHint,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.laneWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = "Hold 3 seconds for SOS",
                        tint = palette.brake,
                        modifier = Modifier.size(40.dp)
                    )
                    Column {
                        Text(
                            text = if (isHolding) "HOLDING..." else "HOLD SOS",
                            style = MaterialTheme.typography.headlineMedium,
                            color = palette.brake,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = coordsHint,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.laneWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (holdProgress > 0f) {
                LinearProgressIndicator(
                    progress = { holdProgress },
                    color = palette.brake,
                    trackColor = Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .align(Alignment.BottomCenter)
                )
            }
        }
    }
}

fun formatElapsed(totalSeconds: Long): String {
    val hrs = totalSeconds / 3600
    val mins = (totalSeconds % 3600) / 60
    val secs = totalSeconds % 60
    return if (hrs > 0) String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    else String.format(Locale.US, "%02d:%02d", mins, secs)
}
