package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Straight
import androidx.compose.material.icons.filled.TurnLeft
import androidx.compose.material.icons.filled.TurnRight
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.Player
import com.example.data.OfflineRegion
import com.example.data.OfflineRegionCatalogPreset
import com.example.data.OfflineTileDownloadProgress
import com.example.data.RideSettings
import com.example.data.SavedPlace
import com.example.data.SpeedUnit
import com.example.music.ExternalNowPlaying
import com.example.music.MusicPlaybackState
import com.example.nav.InstalledNavApp
import com.example.nav.NavAppLauncher
import com.example.nav.NavState
import com.example.nav.rememberGoogleMapsSdkReady
import com.example.ride.RideState
import com.example.ui.theme.LocalRidePalette
import com.example.voice.VoiceCommandUiState
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.TileProvider
import com.google.maps.android.compose.CameraMoveStartedReason
import com.google.maps.android.compose.Circle
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapType
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.TileOverlay
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberTileOverlayState
import kotlinx.coroutines.launch
import java.util.Locale

private const val NIGHT_MAP_STYLE_JSON = """
[
  {"elementType":"geometry","stylers":[{"color":"#161920"}]},
  {"elementType":"labels.text.fill","stylers":[{"color":"#9aa3b2"}]},
  {"elementType":"labels.text.stroke","stylers":[{"color":"#0d0e12"}]},
  {"featureType":"road","elementType":"geometry","stylers":[{"color":"#282d38"}]},
  {"featureType":"road.highway","elementType":"geometry","stylers":[{"color":"#3b4252"}]},
  {"featureType":"water","elementType":"geometry","stylers":[{"color":"#0d131f"}]},
  {"featureType":"poi","stylers":[{"visibility":"off"}]}
]
"""

@Composable
fun MapsScreen(
    rideState: RideState,
    navState: NavState,
    settings: RideSettings,
    voiceState: VoiceCommandUiState,
    predictions: List<PlacePredictionItem>,
    selectedDestination: SavedPlace?,
    offlineRegions: List<OfflineRegion> = emptyList(),
    offlinePresets: List<OfflineRegionCatalogPreset> = emptyList(),
    downloadingRegion: String? = null,
    offlineDownloadProgress: OfflineTileDownloadProgress? = null,
    offlineDownloadError: String? = null,
    offlineTileProvider: TileProvider? = null,
    offlineTileVersion: Int = 0,
    offlineTotalTiles: Int = 0,
    offlineCacheSizeKb: Int = 0,
    isDeviceOffline: Boolean = false,
    offlineTileLayerEnabled: Boolean = false,
    onStartLocationUpdates: () -> Unit,
    onStopLocationUpdates: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectPrediction: (PlacePredictionItem) -> Unit,
    onNavigateToPlace: (SavedPlace) -> Unit,
    onNavigateToCoordinates: (String, LatLng) -> Unit,
    onSaveHome: () -> Unit,
    onSaveWork: () -> Unit,
    onStopNavigation: () -> Unit,
    onDownloadOfflinePreset: (OfflineRegionCatalogPreset) -> Unit = {},
    onDownloadCurrentAreaOffline: () -> Unit = {},
    onDownloadMapAreaOffline: (Double, Double, Int, String?) -> Unit = { _, _, _, _ ->
        onDownloadCurrentAreaOffline()
    },
    onCancelOfflineDownload: () -> Unit = {},
    onClearOfflineDownloadError: () -> Unit = {},
    onToggleOfflineTileLayer: () -> Unit = {},
    onDeleteOfflineRegion: (String) -> Unit = {},
    onClearAllOfflineRegions: () -> Unit = {},
    onTriggerVoiceCommand: () -> Unit,
    media3Player: Player? = null,
    musicPlayback: MusicPlaybackState = MusicPlaybackState(),
    externalNowPlaying: ExternalNowPlaying? = null,
    onOpenMusicLibrary: () -> Unit = {},
    onMediaPlayPause: () -> Unit = {},
    onMediaSkipNext: () -> Unit = {},
    onMediaSkipPrevious: () -> Unit = {},
    onBack: () -> Unit
) {
    val palette = LocalRidePalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var showSearchBar by remember { mutableStateOf(false) }
    var showOfflineDialog by remember { mutableStateOf(false) }
    var forceDayMap by remember(palette.isDayMode) { mutableStateOf(palette.isDayMode) }
    var followRiderCamera by remember { mutableStateOf(true) }
    var navPickerApps by remember { mutableStateOf<List<InstalledNavApp>?>(null) }
    var speedometerExpanded by remember { mutableStateOf(false) }
    val tileOverlayState = rememberTileOverlayState()
    val showOfflineTiles = offlineTileProvider != null &&
        offlineTotalTiles > 0 &&
        (offlineTileLayerEnabled || isDeviceOffline)

    val mapsSdkReady = rememberGoogleMapsSdkReady()

    BackHandler(onBack = onBack)

    DisposableEffect(Unit) {
        onStartLocationUpdates()
        onDispose { onStopLocationUpdates() }
    }

    val mapStyleOptions = remember(forceDayMap) {
        if (forceDayMap) null
        else runCatching { MapStyleOptions(NIGHT_MAP_STYLE_JSON) }.getOrNull()
    }

    val riderLatLng = remember(rideState.latitude, rideState.longitude, rideState.hasLocationFix) {
        if (rideState.hasLocationFix) LatLng(rideState.latitude, rideState.longitude)
        else LatLng(37.7749, -122.4194)
    }

    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.Builder()
            .target(riderLatLng)
            .zoom(16f)
            .tilt(45f)
            .bearing(rideState.bearing)
            .build()
    }

    LaunchedEffect(mapsSdkReady, cameraPositionState.isMoving, cameraPositionState.cameraMoveStartedReason) {
        if (mapsSdkReady &&
            cameraPositionState.isMoving &&
            cameraPositionState.cameraMoveStartedReason == CameraMoveStartedReason.GESTURE
        ) {
            followRiderCamera = false
        }
    }

    val hasLocationPermission = remember(context, rideState.hasLocationFix) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    LaunchedEffect(
        mapsSdkReady,
        rideState.latitude,
        rideState.longitude,
        rideState.bearing,
        navState.isNavigating,
        followRiderCamera
    ) {
        if (mapsSdkReady && followRiderCamera && rideState.hasLocationFix) {
            val targetPos = CameraPosition.Builder()
                .target(LatLng(rideState.latitude, rideState.longitude))
                .zoom(if (navState.isNavigating) 17.5f else 15.8f)
                .tilt(if (navState.isNavigating) 50f else 45f)
                .bearing(rideState.bearing)
                .build()
            runCatching {
                cameraPositionState.animate(CameraUpdateFactory.newCameraPosition(targetPos), 600)
            }
        }
    }

    LaunchedEffect(mapsSdkReady, offlineTileVersion, showOfflineTiles) {
        if (mapsSdkReady && showOfflineTiles) {
            runCatching { tileOverlayState.clearTileCache() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.tarmac)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (mapsSdkReady) {
                GoogleMap(
                    modifier = Modifier.fillMaxSize(),
                    cameraPositionState = cameraPositionState,
                    properties = MapProperties(
                        isMyLocationEnabled = rideState.hasLocationFix && hasLocationPermission,
                        mapType = if (showOfflineTiles) MapType.NONE else MapType.NORMAL,
                        mapStyleOptions = if (showOfflineTiles) null else mapStyleOptions
                    ),
                    uiSettings = MapUiSettings(
                        zoomControlsEnabled = false,
                        compassEnabled = false,
                        myLocationButtonEnabled = false
                    ),
                    onMapLongClick = { tappedLatLng ->
                        onNavigateToCoordinates("Dropped Pin", tappedLatLng)
                    }
                ) {
                    if (showOfflineTiles && offlineTileProvider != null) {
                        TileOverlay(
                            tileProvider = offlineTileProvider,
                            state = tileOverlayState,
                            fadeIn = false,
                            transparency = 0f,
                            zIndex = 0f
                        )
                    }
                    if (showOfflineDialog || showOfflineTiles) {
                        offlineRegions.forEach { region ->
                            Circle(
                                center = LatLng(region.centerLat, region.centerLng),
                                radius = region.radiusKm * 1000.0,
                                strokeColor = palette.reflector,
                                fillColor = palette.reflector.copy(alpha = if (showOfflineDialog) 0.10f else 0.03f),
                                strokeWidth = if (showOfflineDialog) 5f else 3f,
                                zIndex = 1f
                            )
                        }
                    }
                    if (navState.polylinePoints.isNotEmpty()) {
                        Polyline(
                            points = navState.polylinePoints,
                            color = palette.sodium,
                            width = 16f
                        )
                    }
                    navState.destinationLatLng?.let { dest ->
                        Marker(
                            state = MarkerState(position = dest),
                            title = navState.destinationName
                        )
                    }
                }
            } else {
                CockpitFallbackMapCanvas(
                    riderLatLng = riderLatLng,
                    rideState = rideState,
                    navState = navState,
                    offlineRegions = offlineRegions,
                    offlineTileProvider = offlineTileProvider,
                    offlineTileVersion = offlineTileVersion,
                    offlineTotalTiles = offlineTotalTiles,
                    isDeviceOffline = isDeviceOffline,
                    showOfflineTiles = showOfflineTiles,
                    onMapLongClick = { tappedLatLng ->
                        onNavigateToCoordinates("Dropped Pin", tappedLatLng)
                    }
                )
            }
        }

        // Top HUD overlay with gloved >= 72dp buttons
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onBack,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.tarmac.copy(alpha = 0.94f),
                        contentColor = palette.laneWhite
                    ),
                    border = BorderStroke(1.dp, palette.hairline),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .height(80.dp)
                        .width(132.dp)
                        .testTag("maps_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("BACK", style = MaterialTheme.typography.titleLarge)
                }

                if (navState.isNavigating) {
                    Surface(
                        color = palette.tarmac.copy(alpha = 0.94f),
                        border = BorderStroke(2.dp, palette.sodium),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(80.dp)
                            .testTag("next_turn_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = maneuverIcon(navState.maneuverType),
                                contentDescription = navState.maneuverType,
                                tint = palette.sodium,
                                modifier = Modifier.size(42.dp)
                            )
                            Text(
                                text = formatTurnDistance(navState.distanceToTurnMeters, settings.speedUnit),
                                style = MaterialTheme.typography.headlineMedium,
                                color = palette.sodium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = navState.nextInstruction,
                                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                                color = palette.laneWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                } else {
                    Button(
                        onClick = { showSearchBar = !showSearchBar },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.tarmac.copy(alpha = 0.94f),
                            contentColor = palette.laneWhite
                        ),
                        border = BorderStroke(1.dp, palette.hairline),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(80.dp)
                            .testTag("maps_search_toggle")
                    ) {
                        Icon(Icons.Default.Search, contentDescription = "Search", tint = palette.sodium, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("SEARCH", style = MaterialTheme.typography.titleLarge, maxLines = 1)
                    }

                    Button(
                        onClick = { settings.homePlace?.let(onNavigateToPlace) },
                        enabled = settings.homePlace != null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.kerb.copy(alpha = 0.94f),
                            contentColor = palette.laneWhite
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .height(80.dp)
                            .width(106.dp)
                            .testTag("maps_home_shortcut")
                    ) {
                        Icon(Icons.Default.Home, contentDescription = "Home", tint = palette.reflector, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("HOME", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    }

                    Button(
                        onClick = { settings.workPlace?.let(onNavigateToPlace) },
                        enabled = settings.workPlace != null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.kerb.copy(alpha = 0.94f),
                            contentColor = palette.laneWhite
                        ),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .height(80.dp)
                            .width(106.dp)
                            .testTag("maps_work_shortcut")
                    ) {
                        Icon(Icons.Default.Work, contentDescription = "Work", tint = palette.sodium, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("WORK", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    }

                    Button(
                        onClick = { showOfflineDialog = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.kerb.copy(alpha = 0.94f),
                            contentColor = palette.laneWhite
                        ),
                        border = BorderStroke(1.dp, if (offlineRegions.isNotEmpty()) palette.reflector else palette.hairline),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .height(80.dp)
                            .width(114.dp)
                            .testTag("maps_offline_button")
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = "Offline Maps", tint = palette.reflector, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("OFFLINE", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    }
                }

                // Day/Night map style toggle
                Button(
                    onClick = { forceDayMap = !forceDayMap },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.tarmac.copy(alpha = 0.94f),
                        contentColor = palette.laneWhite
                    ),
                    border = BorderStroke(1.dp, palette.hairline),
                    contentPadding = PaddingValues(0.dp),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .size(80.dp)
                        .testTag("maps_day_night_button")
                ) {
                    Icon(Icons.Default.Brightness6, contentDescription = "Toggle map style", tint = palette.sodium, modifier = Modifier.size(30.dp))
                }

                // Re-center follow camera button
                Button(
                    onClick = {
                        followRiderCamera = true
                        if (mapsSdkReady) {
                            scope.launch {
                                val pos = CameraPosition.Builder()
                                    .target(riderLatLng)
                                    .zoom(if (navState.isNavigating) 17.5f else 15.8f)
                                    .tilt(45f)
                                    .bearing(rideState.bearing)
                                    .build()
                                runCatching {
                                    cameraPositionState.animate(CameraUpdateFactory.newCameraPosition(pos), 450)
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (followRiderCamera) palette.sodium else palette.tarmac.copy(alpha = 0.94f),
                        contentColor = if (followRiderCamera) palette.tarmac else palette.laneWhite
                    ),
                    border = BorderStroke(1.dp, palette.sodium),
                    contentPadding = PaddingValues(0.dp),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .size(80.dp)
                        .testTag("maps_recenter_button")
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = "Re-center map", modifier = Modifier.size(30.dp))
                }

                Button(
                    onClick = onTriggerVoiceCommand,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (voiceState.isListening) palette.sodium else palette.tarmac.copy(alpha = 0.94f),
                        contentColor = if (voiceState.isListening) palette.tarmac else palette.sodium
                    ),
                    border = BorderStroke(2.dp, palette.sodium),
                    contentPadding = PaddingValues(0.dp),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .size(80.dp)
                        .testTag("maps_voice_button")
                ) {
                    Icon(
                        imageVector = if (voiceState.isListening) Icons.Default.GraphicEq else Icons.Default.Mic,
                        contentDescription = "Voice navigation command",
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            if (showSearchBar && !navState.isNavigating) {
                Surface(
                    color = palette.tarmac.copy(alpha = 0.96f),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, palette.hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = {
                                    searchQuery = it
                                    onSearchQueryChange(it)
                                },
                                placeholder = { Text("Enter destination (Places, Offline Cache, or Geocoder)") },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = palette.laneWhite,
                                    unfocusedTextColor = palette.laneWhite,
                                    focusedBorderColor = palette.sodium
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("maps_search_input")
                            )
                            Button(
                                onClick = { showSearchBar = false },
                                modifier = Modifier.size(width = 88.dp, height = 80.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Close search", modifier = Modifier.size(32.dp))
                            }
                        }

                        if (predictions.isNotEmpty()) {
                            LazyColumn(
                                modifier = Modifier.height(210.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(predictions, key = { it.placeId }) { pred ->
                                    Surface(
                                        onClick = {
                                            showSearchBar = false
                                            onSelectPrediction(pred)
                                        },
                                        color = palette.kerb,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(80.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .padding(horizontal = 18.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.Navigation, contentDescription = null, tint = palette.sodium, modifier = Modifier.size(28.dp))
                                            Spacer(Modifier.width(12.dp))
                                            Column {
                                                Text(pred.primaryText, style = MaterialTheme.typography.titleLarge, color = palette.laneWhite, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(pred.secondaryText, style = MaterialTheme.typography.labelMedium, color = palette.dust, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isDeviceOffline || showOfflineTiles || offlineTotalTiles > 0 || offlineDownloadProgress != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isDeviceOffline || showOfflineTiles) {
                        Surface(
                            color = palette.tarmac.copy(alpha = 0.94f),
                            border = BorderStroke(
                                1.5.dp,
                                if (offlineTotalTiles > 0) palette.reflector else palette.sodium
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.testTag("maps_offline_status_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (isDeviceOffline) Icons.Default.CloudOff else Icons.Default.Layers,
                                    contentDescription = "Offline map active",
                                    tint = if (offlineTotalTiles > 0) palette.reflector else palette.sodium,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = when {
                                        isDeviceOffline && offlineTotalTiles > 0 ->
                                            "NO CELLULAR • OFFLINE TILES ($offlineTotalTiles)"
                                        isDeviceOffline ->
                                            "NO CELLULAR • COMPASS MODE"
                                        else ->
                                            "OFFLINE TILE OVERLAY ($offlineTotalTiles)"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = palette.laneWhite
                                )
                            }
                        }
                    }

                    if (!isDeviceOffline && offlineTotalTiles > 0) {
                        Surface(
                            onClick = onToggleOfflineTileLayer,
                            color = if (offlineTileLayerEnabled) palette.reflector else palette.tarmac.copy(alpha = 0.94f),
                            border = BorderStroke(1.dp, palette.reflector),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.testTag("maps_offline_layer_toggle")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Layers,
                                    contentDescription = "Toggle offline map tiles",
                                    tint = if (offlineTileLayerEnabled) palette.tarmac else palette.reflector,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (offlineTileLayerEnabled) "LIVE MAP" else "PREVIEW OFFLINE",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (offlineTileLayerEnabled) palette.tarmac else palette.reflector
                                )
                            }
                        }
                    }

                    offlineDownloadProgress?.let { p ->
                        Surface(
                            onClick = { showOfflineDialog = true },
                            color = palette.kerbElevated.copy(alpha = 0.95f),
                            border = BorderStroke(1.5.dp, palette.sodium),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = "TILES ${p.downloadedTiles}/${p.totalTiles}",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.sodium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            navState.errorMessage?.let { err ->
                Surface(
                    color = palette.brake.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.laneWhite,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }

        // Bottom HUD: High-Contrast Speedometer Overlay + ETA / External Nav Picker / END
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            DigitalSpeedometerOverlay(
                rideState = rideState,
                settings = settings,
                isOfflineGuidance = navState.isOfflineGuidance,
                expanded = speedometerExpanded,
                onToggleExpanded = { speedometerExpanded = !speedometerExpanded },
                overlayTestTag = "maps_speedometer_overlay",
                valueTestTag = "maps_speedometer_value"
            )

            if (navState.isNavigating || selectedDestination != null) {
                val activeDestLatLng = navState.destinationLatLng
                    ?: selectedDestination?.let { LatLng(it.lat, it.lng) }
                val activeDestName = navState.destinationName.ifBlank { selectedDestination?.name.orEmpty() }

                Surface(
                    color = palette.tarmac.copy(alpha = 0.95f),
                    border = BorderStroke(1.dp, palette.hairline),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(100.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (navState.isNavigating) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (navState.isRerouting) "REROUTING..." else "ETA ${navState.eta}",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = palette.reflector,
                                    maxLines = 1
                                )
                                Text(
                                    text = "${formatTurnDistance(navState.remainingDistanceMeters, settings.speedUnit)} • $activeDestName",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.dust,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else if (selectedDestination != null) {
                            Text(
                                text = selectedDestination.name,
                                style = MaterialTheme.typography.titleLarge,
                                color = palette.laneWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (activeDestLatLng != null) {
                            Button(
                                onClick = {
                                    navPickerApps = NavAppLauncher.discoverInstalledNavApps(
                                        context = context,
                                        lat = activeDestLatLng.latitude,
                                        lng = activeDestLatLng.longitude,
                                        destName = activeDestName
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.reflector,
                                    contentColor = palette.tarmac
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .height(80.dp)
                                    .testTag("maps_start_external_nav_button")
                            ) {
                                Icon(Icons.Default.Directions, contentDescription = "Start navigation", modifier = Modifier.size(28.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("START", style = MaterialTheme.typography.titleLarge)
                            }
                        }

                        if (selectedDestination != null) {
                            Button(
                                onClick = onSaveHome,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.kerbElevated),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.height(80.dp)
                            ) { Text("SET HOME", style = MaterialTheme.typography.titleMedium) }
                            Button(
                                onClick = onSaveWork,
                                colors = ButtonDefaults.buttonColors(containerColor = palette.kerbElevated),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.height(80.dp)
                            ) { Text("SET WORK", style = MaterialTheme.typography.titleMedium) }
                        }

                        if (navState.isNavigating) {
                            Button(
                                onClick = onStopNavigation,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.brake,
                                    contentColor = palette.laneWhite
                                ),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .height(80.dp)
                                    .width(120.dp)
                                    .testTag("maps_end_route_button")
                            ) {
                                Text("END", style = MaterialTheme.typography.headlineMedium)
                            }
                        }
                    }
                }
            }
        }

        // Media3 Motorcycle Cockpit Playback Control Overlay (docked clear of top HUD and bottom ETA card)
        if (!(showSearchBar && !navState.isNavigating)) {
            val hasBottomNavCard = navState.isNavigating || selectedDestination != null
            FloatingMediaPlaybackOverlay(
                player = media3Player,
                playback = musicPlayback,
                externalNowPlaying = externalNowPlaying,
                dockAtTopEnd = hasBottomNavCard,
                topClearanceDp = if (hasBottomNavCard) 104.dp else 0.dp,
                initialExpanded = false,
                onOpenMusicLibrary = onOpenMusicLibrary,
                onPlayPauseFallback = onMediaPlayPause,
                onSkipNextFallback = onMediaSkipNext,
                onSkipPreviousFallback = onMediaSkipPrevious
            )
        }
    }

    // "Navigate With..." External Turn-by-Turn App Picker In-Tree Modal
    navPickerApps?.let { apps ->
        BackHandler { navPickerApps = null }
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.tarmac.copy(alpha = 0.82f))
                    .pointerInput(Unit) { detectTapGestures { navPickerApps = null } }
            )
            Surface(
                color = palette.tarmac,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.5.dp, palette.hairline),
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp)
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .testTag("nav_app_picker_modal")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Navigate With",
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.laneWhite
                    )
                    if (apps.isEmpty()) {
                        Text(
                            "No external turn-by-turn navigation app was detected. Install Google Maps or continue with RideMode compass guidance.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = palette.dust
                        )
                        Button(
                            onClick = {
                                navPickerApps = null
                                NavAppLauncher.openPlayStoreMapsFallback(context)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(72.dp)
                        ) {
                            Text("GET GOOGLE MAPS", style = MaterialTheme.typography.titleLarge)
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            apps.forEach { appItem ->
                                Button(
                                    onClick = {
                                        NavAppLauncher.launchApp(context, appItem)
                                        navPickerApps = null
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.kerbElevated,
                                        contentColor = palette.laneWhite
                                    ),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(76.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        appItem.icon?.let { drawable ->
                                            val bmp = remember(appItem.packageName) {
                                                drawable.toBitmap(64, 64).asImageBitmap()
                                            }
                                            Image(
                                                bitmap = bmp,
                                                contentDescription = appItem.label,
                                                modifier = Modifier.size(36.dp)
                                            )
                                        }
                                        Text(appItem.label, style = MaterialTheme.typography.titleLarge)
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = { navPickerApps = null },
                            modifier = Modifier.height(52.dp)
                        ) {
                            Text("CLOSE", style = MaterialTheme.typography.titleLarge, color = palette.sodium)
                        }
                    }
                }
            }
        }
    }

    // Offline Map Regions Manager Dialog
    if (showOfflineDialog) {
        val targetCenter = if (mapsSdkReady) cameraPositionState.position.target else riderLatLng
        OfflineRegionsDialog(
            targetLat = targetCenter.latitude,
            targetLng = targetCenter.longitude,
            offlineRegions = offlineRegions,
            offlinePresets = offlinePresets,
            downloadingRegion = downloadingRegion,
            downloadProgress = offlineDownloadProgress,
            downloadError = offlineDownloadError,
            offlineTotalTiles = offlineTotalTiles,
            offlineCacheSizeKb = offlineCacheSizeKb,
            isOfflineLayerActive = offlineTileLayerEnabled,
            isDeviceOffline = isDeviceOffline,
            onToggleOfflineLayer = onToggleOfflineTileLayer,
            onDownloadArea = { lat, lng, radiusKm, customName ->
                onDownloadMapAreaOffline(lat, lng, radiusKm, customName)
            },
            onDownloadPreset = { preset ->
                onDownloadOfflinePreset(preset)
                followRiderCamera = false
                if (mapsSdkReady) {
                    scope.launch {
                        runCatching {
                            cameraPositionState.animate(
                                CameraUpdateFactory.newLatLngZoom(LatLng(preset.lat, preset.lng), 12.2f),
                                450
                            )
                        }
                    }
                }
            },
            onCancelDownload = onCancelOfflineDownload,
            onClearError = onClearOfflineDownloadError,
            onFocusRegion = { region ->
                showOfflineDialog = false
                followRiderCamera = false
                if (!offlineTileLayerEnabled) {
                    onToggleOfflineTileLayer()
                }
                if (mapsSdkReady) {
                    scope.launch {
                        runCatching {
                            cameraPositionState.animate(
                                CameraUpdateFactory.newLatLngZoom(LatLng(region.centerLat, region.centerLng), 12.5f),
                                500
                            )
                        }
                    }
                }
            },
            onDeleteRegion = onDeleteOfflineRegion,
            onClearAll = onClearAllOfflineRegions,
            onDismiss = { showOfflineDialog = false }
        )
    }
}

private fun maneuverIcon(maneuver: String): ImageVector {
    val upper = maneuver.uppercase(Locale.US)
    return when {
        upper.contains("LEFT") -> Icons.Default.TurnLeft
        upper.contains("RIGHT") -> Icons.Default.TurnRight
        else -> Icons.Default.Straight
    }
}

private fun formatTurnDistance(meters: Int, unit: SpeedUnit): String {
    return if (unit == SpeedUnit.KMH) {
        if (meters >= 1000) String.format(Locale.US, "%.1f km", meters / 1000f)
        else "$meters m"
    } else {
        val feet = (meters * 3.28084f).toInt()
        if (feet >= 1000) String.format(Locale.US, "%.1f mi", meters / 1609.34f)
        else "$feet ft"
    }
}
