package com.example.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.RideSettings
import com.example.data.SpeedUnit
import com.example.ride.RideState
import com.example.ui.theme.DisplayFontFamily
import com.example.ui.theme.LocalRidePalette
import com.example.ui.theme.MonoFontFamily
import kotlin.math.roundToInt

/**
 * High-contrast, glove-friendly real-time digital speedometer overlay driven by Fused Location
 * telemetry from [RideState]. Tap anywhere on the overlay to toggle Expanded Cockpit HUD mode.
 */
@Composable
fun DigitalSpeedometerOverlay(
    rideState: RideState,
    settings: RideSettings,
    isOfflineGuidance: Boolean = false,
    expanded: Boolean = false,
    onToggleExpanded: () -> Unit = {},
    overlayTestTag: String = "maps_speedometer_overlay",
    valueTestTag: String = "maps_speedometer_value",
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current

    val speedNumeric = remember(rideState.speedMps, settings.speedUnit) {
        if (settings.speedUnit == SpeedUnit.KMH) rideState.speedKmh else rideState.speedMph
    }
    val speedInt = remember(speedNumeric) {
        speedNumeric.roundToInt().coerceAtLeast(0)
    }
    val limitNumeric = remember(
        rideState.roadSpeedLimitValue,
        rideState.roadSpeedLimitUnit,
        settings.speedAlertKmh,
        settings.speedUnit
    ) {
        rideState.effectiveSpeedLimitDisplay(settings)
    }
    val hasRoadLimit = rideState.hasRoadSpeedLimit()
    val limitKmh = remember(rideState.roadSpeedLimitKmh, settings.speedAlertKmh) {
        rideState.effectiveSpeedLimitKmh(settings)
    }
    val isOverspeed = rideState.isExceedingSpeedLimit(settings)
    val isCaution = !isOverspeed && rideState.hasLocationFix &&
        limitKmh > 0f && rideState.speedKmh >= limitKmh * 0.85f
    val maxScale = if (settings.speedUnit == SpeedUnit.KMH) 180f else 115f
    val progress = (speedNumeric / maxScale).coerceIn(0f, 1f)

    val pulseTransition = rememberInfiniteTransition(label = "overspeed_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480),
            repeatMode = RepeatMode.Reverse
        ),
        label = "overspeed_border_alpha"
    )

    val baseBorderColor by animateColorAsState(
        targetValue = when {
            isOverspeed -> palette.brake
            isCaution -> palette.sodium
            rideState.hasLocationFix -> palette.reflector
            else -> palette.hairline
        },
        label = "speed_border_color"
    )
    val effectiveBorderColor = if (isOverspeed) {
        baseBorderColor.copy(alpha = pulseAlpha)
    } else {
        baseBorderColor
    }

    val surfaceBrush = if (isOverspeed) {
        Brush.verticalGradient(
            colors = listOf(
                palette.brake.copy(alpha = 0.38f),
                palette.tarmac.copy(alpha = 0.97f)
            )
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(
                palette.kerbElevated.copy(alpha = 0.96f),
                palette.tarmac.copy(alpha = 0.97f)
            )
        )
    }

    val gpsStatusText = when {
        isOfflineGuidance -> "OFFLINE"
        rideState.hasLocationFix && rideState.gpsAccuracyM > 0f ->
            "GPS ±${rideState.gpsAccuracyM.roundToInt()}m"
        rideState.hasLocationFix -> "GPS LOCK"
        else -> "GPS WAIT"
    }
    val gpsStatusColor = when {
        isOfflineGuidance -> palette.sodium
        rideState.hasLocationFix -> palette.reflector
        else -> palette.dust
    }

    val headingLabel = remember(rideState.bearing, rideState.hasLocationFix) {
        if (!rideState.hasLocationFix) "--"
        else cardinalHeading(rideState.bearing)
    }

    Surface(
        onClick = onToggleExpanded,
        color = Color.Transparent,
        border = BorderStroke(if (isOverspeed) 3.5.dp else 2.5.dp, effectiveBorderColor),
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
            .widthIn(min = if (expanded) 264.dp else 212.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(surfaceBrush)
            .testTag(overlayTestTag)
    ) {
        AnimatedContent(
            targetState = expanded,
            label = "speedometer_hud_size"
        ) { isExpanded ->
            if (isExpanded) {
                Column(
                    modifier = Modifier
                        .height(148.dp)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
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
                            Icon(
                                imageVector = if (rideState.hasLocationFix) Icons.Default.GpsFixed else Icons.Default.GpsNotFixed,
                                contentDescription = gpsStatusText,
                                tint = gpsStatusColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = gpsStatusText,
                                style = MaterialTheme.typography.labelLarge,
                                color = gpsStatusColor,
                                maxLines = 1
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        if (isOverspeed) {
                            Surface(
                                color = palette.brake,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Warning,
                                        contentDescription = "Overspeed",
                                        tint = palette.laneWhite,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "OVER $limitNumeric",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.laneWhite,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "HDG $headingLabel",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.sodium,
                                maxLines = 1
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = speedInt.toString(),
                                style = MaterialTheme.typography.displayLarge.copy(
                                    fontFamily = DisplayFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 84.sp,
                                    lineHeight = 84.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (isOverspeed) palette.brake else palette.laneWhite,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.testTag(valueTestTag)
                            )
                            Column(modifier = Modifier.padding(bottom = 12.dp)) {
                                Text(
                                    text = settings.speedUnit.label,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = palette.sodium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (hasRoadLimit) "ROAD LIM" else "ALERT LIM",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = MonoFontFamily
                                    ),
                                    color = palette.dust
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        RoadSpeedLimitSign(
                            limitValue = limitNumeric,
                            isRoadSign = hasRoadLimit,
                            isOverspeed = isOverspeed,
                            unit = settings.speedUnit,
                            sizeDp = 76
                        )
                    }

                    SpeedLinearBar(
                        progress = progress,
                        fillColor = when {
                            isOverspeed -> palette.brake
                            isCaution -> palette.sodium
                            else -> palette.reflector
                        },
                        trackColor = palette.hairline.copy(alpha = 0.6f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .height(100.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = speedInt.toString(),
                            style = MaterialTheme.typography.displayMedium.copy(
                                fontFamily = DisplayFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 62.sp,
                                lineHeight = 64.sp,
                                fontFeatureSettings = "tnum"
                            ),
                            color = if (isOverspeed) palette.brake else palette.laneWhite,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.testTag(valueTestTag)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = settings.speedUnit.label,
                                style = MaterialTheme.typography.titleLarge,
                                color = palette.sodium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                text = if (isOverspeed) "OVER $limitNumeric" else gpsStatusText,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isOverspeed) palette.brake else gpsStatusColor,
                                fontWeight = if (isOverspeed) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        RoadSpeedLimitSign(
                            limitValue = limitNumeric,
                            isRoadSign = hasRoadLimit,
                            isOverspeed = isOverspeed,
                            unit = settings.speedUnit,
                            sizeDp = 64
                        )
                    }

                    SpeedLinearBar(
                        progress = progress,
                        fillColor = when {
                            isOverspeed -> palette.brake
                            isCaution -> palette.sodium
                            else -> palette.reflector
                        },
                        trackColor = palette.hairline.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                    )
                }
            }
        }
    }
}

/**
 * High-contrast Road Speed Limit Sign rendered alongside the speedometer.
 * Shows an authentic white/red circular sign (KPH) or white/black rectangular US-style sign (MPH)
 * when live Speed Limits API data is active, or a muted fallback limit badge otherwise.
 */
@Composable
fun RoadSpeedLimitSign(
    limitValue: Int,
    isRoadSign: Boolean,
    isOverspeed: Boolean,
    unit: SpeedUnit,
    sizeDp: Int = 60,
    testTagName: String = "speed_limit_sign",
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current
    val shape = if (unit == SpeedUnit.KMH) {
        androidx.compose.foundation.shape.CircleShape
    } else {
        RoundedCornerShape(10.dp)
    }
    val faceColor = if (isRoadSign) Color.White else palette.kerb
    val inkColor = if (isRoadSign) Color(0xFF111318) else palette.laneWhite
    val ringColor = when {
        isOverspeed -> palette.brake
        isRoadSign && unit == SpeedUnit.KMH -> palette.brake
        isRoadSign -> Color(0xFF111318)
        else -> palette.hairline
    }

    Surface(
        color = faceColor,
        shape = shape,
        border = BorderStroke(if (isOverspeed || isRoadSign) 3.5.dp else 2.dp, ringColor),
        modifier = modifier
            .size(sizeDp.dp)
            .testTag(testTagName)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!isRoadSign || unit == SpeedUnit.MPH) {
                Text(
                    text = if (isRoadSign) "LIMIT" else "MAX",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = if (sizeDp >= 64) 9.sp else 8.sp,
                        lineHeight = 10.sp
                    ),
                    color = if (isOverspeed) palette.brake else inkColor.copy(alpha = 0.78f),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            Text(
                text = limitValue.toString(),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = DisplayFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = when {
                        sizeDp >= 72 -> 28.sp
                        sizeDp >= 60 -> 24.sp
                        else -> 20.sp
                    },
                    lineHeight = 28.sp,
                    fontFeatureSettings = "tnum"
                ),
                color = if (isOverspeed && !isRoadSign) palette.brake else inkColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Draggable floating real-time speedometer HUD shown over secondary cockpit screens
 * (Music, Calls, Trips, Setup) while a ride is actively recording so riders keep eyes on speed.
 */
@Composable
fun FloatingRideSpeedometerOverlay(
    rideState: RideState,
    settings: RideSettings,
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current
    var expanded by remember { mutableStateOf(false) }
    var minimized by remember { mutableStateOf(false) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val reserveW = with(density) { 180.dp.toPx() }
    val reserveH = with(density) { 120.dp.toPx() }
    val maxWidthPx = (containerSize.width.toFloat() - reserveW).coerceAtLeast(0f)
    val maxHeightPx = (containerSize.height.toFloat() - reserveH).coerceAtLeast(0f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(14.dp)
            .onSizeChanged { containerSize = it }
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset {
                    IntOffset(
                        x = offsetX.coerceIn(-maxWidthPx, 0f).roundToInt(),
                        y = offsetY.coerceIn(0f, maxHeightPx).roundToInt()
                    )
                }
                .pointerInput(maxWidthPx, maxHeightPx) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        offsetX = (offsetX + dragAmount.x).coerceIn(-maxWidthPx, 0f)
                        offsetY = (offsetY + dragAmount.y).coerceIn(0f, maxHeightPx)
                    }
                }
        ) {
            if (minimized) {
                val speedVal = if (settings.speedUnit == SpeedUnit.KMH) {
                    rideState.speedKmh.roundToInt()
                } else {
                    rideState.speedMph.roundToInt()
                }.coerceAtLeast(0)
                Surface(
                    onClick = { minimized = false },
                    color = palette.tarmac.copy(alpha = 0.94f),
                    border = BorderStroke(2.dp, palette.sodium),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .height(72.dp)
                        .testTag("floating_speedometer_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.Speed,
                            contentDescription = "Expand Speedometer",
                            tint = palette.sodium,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            text = "$speedVal ${settings.speedUnit.label}",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = DisplayFontFamily,
                                fontFeatureSettings = "tnum"
                            ),
                            color = palette.laneWhite
                        )
                    }
                }
            } else {
                Column(horizontalAlignment = Alignment.End) {
                    DigitalSpeedometerOverlay(
                        rideState = rideState,
                        settings = settings,
                        expanded = expanded,
                        onToggleExpanded = {
                            if (expanded) {
                                expanded = false
                                minimized = true
                            } else {
                                expanded = true
                            }
                        },
                        overlayTestTag = "floating_speedometer_overlay",
                        valueTestTag = "floating_speedometer_value"
                    )
                    Surface(
                        onClick = { minimized = true },
                        color = palette.kerb.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp),
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .height(48.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.DragIndicator,
                                contentDescription = "Drag or minimize",
                                tint = palette.dust,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "HIDE HUD",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.dust
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedLinearBar(
    progress: Float,
    fillColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = radius
        )
        if (progress > 0.01f) {
            drawRoundRect(
                color = fillColor,
                topLeft = Offset.Zero,
                size = Size(width = size.width * progress, height = size.height),
                cornerRadius = radius
            )
        }
    }
}

fun cardinalHeading(bearingDeg: Float): String {
    val norm = ((bearingDeg % 360f) + 360f) % 360f
    val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    val index = ((norm + 22.5f) / 45f).toInt() % 8
    return "${dirs[index]} ${norm.roundToInt().toString().padStart(3, '0')}°"
}
