package com.example.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.GpxExporter
import com.example.data.PostRideAnalysis
import com.example.data.RideSettings
import com.example.data.RideTrackAnalyzer
import com.example.data.SpeedUnit
import com.example.data.db.TripEntity
import com.example.data.db.TripPointEntity
import com.example.nav.rememberGoogleMapsSdkReady
import com.example.ui.theme.LocalRidePalette
import com.example.ui.theme.MonoFontFamily
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun TripDetailScreen(
    trip: TripEntity?,
    points: List<TripPointEntity>,
    settings: RideSettings,
    onExportGpx: suspend (android.net.Uri) -> Boolean,
    onShareGpxIntent: suspend () -> Intent? = { null },
    onDeleteTrip: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalRidePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var showConfirmDelete by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    val gpxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/gpx+xml")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = onExportGpx(uri)
                exportStatus = if (ok) "GPX exported (${points.size} pts)" else "Export failed"
            }
        }
    }

    val sampledPoints = remember(points) { GpxExporter.downsampleForMap(points, maxPoints = 300) }
    val analysis = remember(trip, points) { RideTrackAnalyzer.analyze(trip, points) }
    val routeLatLngs = remember(sampledPoints) { sampledPoints.map { LatLng(it.lat, it.lng) } }
    val mapsSdkReady = rememberGoogleMapsSdkReady()
    val cameraPositionState = rememberCameraPositionState()

    LaunchedEffect(routeLatLngs, mapsSdkReady) {
        if (!mapsSdkReady) return@LaunchedEffect
        if (routeLatLngs.size >= 2) {
            val builder = LatLngBounds.builder()
            routeLatLngs.forEach { builder.include(it) }
            runCatching {
                cameraPositionState.animate(CameraUpdateFactory.newLatLngBounds(builder.build(), 90))
            }
        } else if (routeLatLngs.size == 1) {
            runCatching {
                cameraPositionState.animate(CameraUpdateFactory.newLatLngZoom(routeLatLngs.first(), 15f))
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.tarmac)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onBack,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.kerb,
                    contentColor = palette.laneWhite
                ),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .height(80.dp)
                    .width(132.dp)
                    .testTag("trip_detail_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                Spacer(Modifier.width(6.dp))
                Text("BACK", style = MaterialTheme.typography.titleLarge)
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center
            ) {
                exportStatus?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.reflector,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("trip_detail_export_status")
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        scope.launch {
                            val shareIntent = onShareGpxIntent()
                            if (shareIntent != null) {
                                runCatching { context.startActivity(shareIntent) }
                                exportStatus = "Ready to share GPX"
                            } else {
                                exportStatus = "No track data"
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.reflector,
                        contentColor = palette.tarmac
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .height(80.dp)
                        .testTag("share_gpx_button")
                ) {
                    Icon(Icons.Default.Share, contentDescription = "Share GPX")
                    Spacer(Modifier.width(6.dp))
                    Text("SHARE GPX", style = MaterialTheme.typography.titleLarge)
                }

                Button(
                    onClick = { gpxLauncher.launch(trip?.let { GpxExporter.suggestedFileName(it) } ?: "ridemode_trip.gpx") },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.sodium,
                        contentColor = palette.tarmac
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .height(80.dp)
                        .testTag("export_gpx_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = "Export GPX")
                    Spacer(Modifier.width(6.dp))
                    Text("SAVE GPX", style = MaterialTheme.typography.titleLarge)
                }

                Button(
                    onClick = { showConfirmDelete = true },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.brake,
                        contentColor = palette.laneWhite
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .height(80.dp)
                        .width(84.dp)
                        .testTag("delete_trip_button")
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete trip")
                }
            }
        }

        if (trip == null) {
            Surface(color = palette.kerb, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxSize()) {
                Column(verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Trip not found", style = MaterialTheme.typography.headlineMedium, color = palette.laneWhite)
                }
            }
        } else {
            val isKmh = settings.speedUnit == SpeedUnit.KMH
            val factor = if (isKmh) 1f else 0.621371f
            val dist = analysis.distanceKm * factor
            val avg = analysis.avgSpeedKmh * factor
            val max = analysis.maxSpeedKmh * factor
            val p95 = analysis.p95SpeedKmh * factor
            val distUnit = if (isKmh) "km" else "mi"
            val spdUnit = settings.speedUnit.label

            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // LEFT: Track Map + Post-Ride Speed Profile Canvas Chart
                Column(
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.56f)
                            .clip(RoundedCornerShape(18.dp))
                            .testTag("trip_detail_map")
                    ) {
                        if (routeLatLngs.isEmpty()) {
                            Surface(color = palette.kerb, modifier = Modifier.fillMaxSize()) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("No GPS points recorded for this trip", style = MaterialTheme.typography.titleLarge, color = palette.dust)
                                }
                            }
                        } else if (mapsSdkReady) {
                            GoogleMap(
                                modifier = Modifier.fillMaxSize(),
                                cameraPositionState = cameraPositionState
                            ) {
                                if (routeLatLngs.size >= 2) {
                                    Polyline(points = routeLatLngs, color = palette.sodium, width = 14f)
                                    Marker(state = MarkerState(position = routeLatLngs.first()), title = "Start")
                                    Marker(state = MarkerState(position = routeLatLngs.last()), title = "Finish")
                                } else {
                                    Marker(state = MarkerState(position = routeLatLngs.first()), title = "Recorded Point")
                                }
                            }
                        } else {
                            TripRouteFallbackCanvas(points = routeLatLngs)
                        }
                    }

                    SpeedTelemetryProfileCard(
                        analysis = analysis,
                        speedFactor = factor,
                        speedUnit = spdUnit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.44f)
                    )
                }

                // RIGHT: Post-Ride Telemetry Breakdown Cards
                val statsScroll = rememberScrollState()
                Column(
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight()
                        .verticalScroll(statsScroll),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatCard(
                        label = "DISTANCE • ${analysis.timeWindowLabel}",
                        value = String.format(Locale.US, "%.2f %s", dist, distUnit),
                        accentValue = true,
                        modifier = Modifier.testTag("trip_detail_distance_card")
                    )
                    StatCard(
                        label = "AVG / P95 / PEAK",
                        value = String.format(Locale.US, "%.0f / %.0f / %.0f %s", avg, p95, max, spdUnit)
                    )
                    StatCard(
                        label = "MOVING / STOPPED",
                        value = "${formatElapsed(analysis.movingDurationSec)} / ${formatElapsed(analysis.stoppedDurationSec)}"
                    )
                    StatCard(
                        label = if (analysis.avgAccuracyM > 0f) {
                            String.format(Locale.US, "ROOM GPS LOG (±%.1fm • %.1fs/pt)", analysis.avgAccuracyM, analysis.sampleIntervalSec)
                        } else {
                            "ROOM GPS LOG"
                        },
                        value = "${analysis.pointCount} pts",
                        modifier = Modifier.testTag("trip_detail_points_card")
                    )
                    if (analysis.hasElevation) {
                        StatCard(
                            label = "ELEV GAIN / RANGE",
                            value = String.format(
                                Locale.US,
                                "+%.0f m (%.0f–%.0f m)",
                                analysis.elevationGainM,
                                analysis.minElevationM,
                                analysis.maxElevationM
                            )
                        )
                    }
                    StatCard(
                        label = "START → END COORDS",
                        value = "${analysis.startCoordLabel} → ${analysis.endCoordLabel}",
                        compactValue = true
                    )
                }
            }
        }
    }

    if (showConfirmDelete) {
        BackHandler { showConfirmDelete = false }
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.tarmac.copy(alpha = 0.82f))
                    .pointerInput(Unit) { detectTapGestures { showConfirmDelete = false } }
            )
            Surface(
                color = palette.tarmac,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.5.dp, palette.hairline),
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp)
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Delete Ride?",
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.laneWhite
                    )
                    Text(
                        text = "This ride and its GPS track will be permanently deleted.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.dust
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                    ) {
                        TextButton(
                            onClick = { showConfirmDelete = false },
                            modifier = Modifier.height(56.dp)
                        ) {
                            Text("CANCEL", style = MaterialTheme.typography.titleMedium, color = palette.sodium)
                        }
                        Button(
                            onClick = {
                                showConfirmDelete = false
                                onDeleteTrip()
                                onBack()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.brake),
                            modifier = Modifier.height(56.dp)
                        ) {
                            Text("DELETE", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedTelemetryProfileCard(
    analysis: PostRideAnalysis,
    speedFactor: Float,
    speedUnit: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current
    Surface(
        color = palette.kerb,
        border = BorderStroke(1.dp, palette.hairline),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.testTag("trip_detail_speed_chart")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "POST-RIDE SPEED PROFILE",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.sodium,
                    maxLines = 1
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "AVG %.0f • PEAK %.0f %s",
                        analysis.avgSpeedKmh * speedFactor,
                        analysis.maxSpeedKmh * speedFactor,
                        speedUnit
                    ),
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                    color = palette.laneWhite,
                    maxLines = 1
                )
            }

            if (analysis.speedSeriesKmh.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("Waiting for speed telemetry", style = MaterialTheme.typography.labelMedium, color = palette.dust)
                }
            } else {
                val peak = (analysis.maxSpeedKmh.coerceAtLeast(10f))
                val avgFraction = (analysis.avgSpeedKmh / peak).coerceIn(0f, 1f)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    val count = analysis.speedSeriesKmh.size
                    val gap = 3.dp.toPx()
                    val barW = ((size.width - gap * (count - 1).coerceAtLeast(0)) / count.coerceAtLeast(1)).coerceAtLeast(2f)
                    analysis.speedSeriesKmh.forEachIndexed { idx, spd ->
                        val frac = (spd / peak).coerceIn(0.06f, 1f)
                        val barH = size.height * frac
                        val x = idx * (barW + gap)
                        val barColor = when {
                            spd >= 80f -> palette.brake
                            spd >= 45f -> palette.sodium
                            else -> palette.reflector
                        }
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(x, size.height - barH),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(3f, 3f)
                        )
                    }
                    val avgY = size.height * (1f - avgFraction)
                    drawLine(
                        color = palette.laneWhite.copy(alpha = 0.7f),
                        start = Offset(0f, avgY),
                        end = Offset(size.width, avgY),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("trip_detail_pace_breakdown"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "STOP ${analysis.stoppedPercent}%",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = palette.dust
                )
                Text(
                    text = "CRUISE ${analysis.cruisePercent}%",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = palette.reflector
                )
                Text(
                    text = "HIGHWAY ${analysis.highwayPercent}%",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = palette.sodium
                )
            }
        }
    }
}

@Composable
private fun StatCard(
    label: String,
    value: String,
    accentValue: Boolean = false,
    compactValue: Boolean = false,
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current
    Surface(
        color = palette.kerb,
        border = BorderStroke(1.dp, palette.hairline),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(68.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = palette.dust,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = if (compactValue) {
                    MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily, fontSize = 14.sp)
                } else {
                    MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                },
                color = if (accentValue) palette.sodium else palette.laneWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
