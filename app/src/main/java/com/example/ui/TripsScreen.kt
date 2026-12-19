package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.GpxExporter
import com.example.data.RideSettings
import com.example.data.SpeedUnit
import com.example.data.db.TripEntity
import com.example.ui.theme.LocalRidePalette
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TripsScreen(
    trips: List<TripEntity>,
    settings: RideSettings,
    onOpenTrip: (Long) -> Unit,
    onExportTripGpx: suspend (Long, android.net.Uri) -> Boolean = { _, _ -> false },
    onDeleteTripWithBackup: suspend (Long) -> Boolean = { false },
    onUndoDeleteTrip: () -> Unit = {},
    onExportAllZip: suspend (android.net.Uri) -> Boolean = { false },
    onOpenSettings: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalRidePalette.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val dateFormat = remember { SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.US) }
    val monthFormat = remember { SimpleDateFormat("MMMM yyyy", Locale.US) }
    var pendingDeleteTrip by remember { mutableStateOf<TripEntity?>(null) }
    var pendingExportTripId by remember { mutableStateOf<Long?>(null) }

    val rowGpxLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/gpx+xml")
    ) { uri ->
        val tripId = pendingExportTripId
        pendingExportTripId = null
        if (uri != null && tripId != null) {
            scope.launch {
                val ok = onExportTripGpx(tripId, uri)
                snackbarHostState.showSnackbar(
                    message = if (ok) "GPX route saved for analysis" else "GPX export failed"
                )
            }
        }
    }

    val zipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = onExportAllZip(uri)
                snackbarHostState.showSnackbar(
                    message = if (ok) "All trips exported as GPX ZIP archive" else "Export failed"
                )
            }
        }
    }

    val isKmh = settings.speedUnit == SpeedUnit.KMH
    val distUnit = if (isKmh) "km" else "mi"
    val totalDist = remember(trips, isKmh) {
        val raw = trips.sumOf { it.distanceKm }
        if (isKmh) raw else raw * 0.621371
    }
    val totalMovingSec = remember(trips) {
        trips.sumOf { trip ->
            if (trip.endTime > trip.startTime) (trip.endTime - trip.startTime) / 1000L
            else trip.movingTimeSec
        }
    }
    val groupedByMonth = remember(trips) {
        trips.groupBy { monthFormat.format(Date(it.startTime)) }
    }

    BackHandler(onBack = onBack)

    Scaffold(
        containerColor = palette.tarmac,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.tarmac)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(innerPad)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                        .width(140.dp)
                        .testTag("trips_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    Spacer(Modifier.width(8.dp))
                    Text("BACK", style = MaterialTheme.typography.titleLarge)
                }

                // Total Summary Pill
                Surface(
                    color = palette.kerb,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(80.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("RIDES", style = MaterialTheme.typography.labelMedium, color = palette.dust)
                            Text("${trips.size}", style = MaterialTheme.typography.titleLarge, color = palette.laneWhite)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("TOTAL", style = MaterialTheme.typography.labelMedium, color = palette.dust)
                            Text(String.format(Locale.US, "%.1f %s", totalDist, distUnit), style = MaterialTheme.typography.titleLarge, color = palette.sodium)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("TIME", style = MaterialTheme.typography.labelMedium, color = palette.dust)
                            Text(formatElapsed(totalMovingSec), style = MaterialTheme.typography.titleLarge, color = palette.reflector)
                        }
                    }
                }

                if (trips.isNotEmpty()) {
                    Button(
                        onClick = { zipLauncher.launch("RideMode_All_Trips.zip") },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.sodium,
                            contentColor = palette.tarmac
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .height(80.dp)
                            .testTag("export_all_zip_button")
                    ) {
                        Icon(Icons.Default.Archive, contentDescription = "Export All ZIP")
                        Spacer(Modifier.width(6.dp))
                        Text("EXPORT ALL", style = MaterialTheme.typography.titleMedium)
                    }
                }

                Surface(
                    onClick = onOpenSettings,
                    color = palette.kerb,
                    border = BorderStroke(1.dp, palette.sodium),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.height(80.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Build, contentDescription = "Service", tint = palette.sodium)
                        val due = if (isKmh) settings.serviceDueInKm else settings.serviceDueInKm * 0.621371
                        Text("${due.toInt()} $distUnit", style = MaterialTheme.typography.titleMedium, color = palette.laneWhite)
                    }
                }
            }

            if (trips.isEmpty()) {
                Surface(
                    color = palette.kerb,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(28.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Default.Route, contentDescription = null, tint = palette.sodium, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("No rides yet. Start a ride and it will appear here.", style = MaterialTheme.typography.headlineMedium, color = palette.laneWhite)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    groupedByMonth.forEach { (monthLabel, monthTrips) ->
                        item(key = "header_$monthLabel") {
                            Text(
                                text = monthLabel.uppercase(Locale.US),
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.sodium,
                                modifier = Modifier.padding(vertical = 4.dp, horizontal = 4.dp)
                            )
                        }
                        items(monthTrips, key = { it.id }) { trip ->
                            val dist = if (isKmh) trip.distanceKm else trip.distanceKm * 0.621371
                            val durationSec = if (trip.endTime > trip.startTime) {
                                (trip.endTime - trip.startTime) / 1000L
                            } else {
                                trip.movingTimeSec
                            }

                            Surface(
                                onClick = { onOpenTrip(trip.id) },
                                color = palette.kerb,
                                border = BorderStroke(1.dp, if (trip.isFinished) palette.hairline else palette.reflector),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(92.dp)
                                    .testTag("trip_item_${trip.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(start = 18.dp, end = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = dateFormat.format(Date(trip.startTime)),
                                                style = MaterialTheme.typography.titleLarge,
                                                color = palette.laneWhite
                                            )
                                            if (trip.startedAuto) {
                                                Surface(
                                                    color = palette.reflector.copy(alpha = 0.2f),
                                                    shape = RoundedCornerShape(8.dp)
                                                ) {
                                                    Text(
                                                        text = "AUTO",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = palette.reflector,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            text = if (trip.isFinished) "Recorded Ride" else "Active / Recovering",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (trip.isFinished) palette.dust else palette.reflector
                                        )
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = String.format(Locale.US, "%.1f %s", dist, distUnit),
                                            style = MaterialTheme.typography.headlineMedium,
                                            color = palette.sodium
                                        )
                                        Text(
                                            text = formatElapsed(durationSec),
                                            style = MaterialTheme.typography.titleLarge,
                                            color = palette.laneWhite
                                        )
                                        Button(
                                            onClick = {
                                                pendingExportTripId = trip.id
                                                rowGpxLauncher.launch(GpxExporter.suggestedFileName(trip))
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = palette.sodium,
                                                contentColor = palette.tarmac
                                            ),
                                            contentPadding = PaddingValues(horizontal = 10.dp),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .height(72.dp)
                                                .testTag("export_row_gpx_${trip.id}")
                                        ) {
                                            Icon(Icons.Default.Download, contentDescription = "Export GPX")
                                            Spacer(Modifier.width(4.dp))
                                            Text("GPX", style = MaterialTheme.typography.titleMedium)
                                        }
                                        Button(
                                            onClick = { pendingDeleteTrip = trip },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = palette.brake.copy(alpha = 0.25f),
                                                contentColor = palette.brake
                                            ),
                                            contentPadding = PaddingValues(0.dp),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .size(72.dp)
                                                .testTag("delete_trip_row_${trip.id}")
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete ride")
                                        }
                                        Icon(Icons.Default.ChevronRight, contentDescription = "View details", tint = palette.dust)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeleteTrip?.let { target ->
        BackHandler { pendingDeleteTrip = null }
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.tarmac.copy(alpha = 0.82f))
                    .pointerInput(Unit) { detectTapGestures { pendingDeleteTrip = null } }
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
                        text = "Delete ride recorded on ${dateFormat.format(Date(target.startTime))}?",
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.dust
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                    ) {
                        TextButton(
                            onClick = { pendingDeleteTrip = null },
                            modifier = Modifier.height(56.dp)
                        ) {
                            Text("CANCEL", style = MaterialTheme.typography.titleMedium, color = palette.sodium)
                        }
                        Button(
                            onClick = {
                                pendingDeleteTrip = null
                                scope.launch {
                                    val ok = onDeleteTripWithBackup(target.id)
                                    if (ok) {
                                        val res = snackbarHostState.showSnackbar(
                                            message = "Ride deleted",
                                            actionLabel = "UNDO",
                                            duration = SnackbarDuration.Short
                                        )
                                        if (res == SnackbarResult.ActionPerformed) {
                                            onUndoDeleteTrip()
                                        }
                                    }
                                }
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
