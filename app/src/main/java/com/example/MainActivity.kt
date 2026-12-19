package com.example

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ui.CallsMessagesScreen
import com.example.ui.CallsRoute
import com.example.ui.CrashAlertOverlay
import com.example.ui.DashboardRoute
import com.example.ui.DashboardScreen
import com.example.ui.EmergencyContactsRoute
import com.example.ui.EmergencyContactsScreen
import com.example.ui.FeaturePermissionScope
import com.example.ui.FloatingMediaPlaybackOverlay
import com.example.ui.FloatingRideSpeedometerOverlay
import com.example.ui.IncomingCallOverlay
import com.example.ui.MapsRoute
import com.example.ui.MapsScreen
import com.example.ui.MusicRoute
import com.example.ui.MusicScreen
import com.example.ui.PermissionFlowRoute
import com.example.ui.PermissionFlowScreen
import com.example.ui.RideModeViewModel
import com.example.ui.SettingsRoute
import com.example.ui.SettingsScreen
import com.example.ui.TripDetailRoute
import com.example.ui.TripDetailScreen
import com.example.ui.TripsRoute
import com.example.ui.TripsScreen
import com.example.ui.VoiceCommandFeedbackOverlay
import com.example.ui.VoiceNavigationTarget
import com.example.ui.missingPermissionsForScope
import com.example.ui.theme.RideModeTheme

class MainActivity : ComponentActivity() {

    private val viewModel: RideModeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val isAutoDark by viewModel.isAutoDark.collectAsStateWithLifecycle()

            DisposableEffect(settings.keepScreenOn) {
                if (settings.keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                onDispose { }
            }

            RideModeTheme(
                brightnessMode = settings.brightnessMode,
                isAutoDark = isAutoDark
            ) {
                RideModeRoot(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemStatuses()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && viewModel.handleHardwareMediaKey(event)) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

@Composable
private fun RideModeRoot(viewModel: RideModeViewModel) {
    val navController = rememberNavController()
    val context = LocalContext.current

    val rideState by viewModel.rideState.collectAsStateWithLifecycle()
    val navState by viewModel.navState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val media3Controller by viewModel.media3Controller.collectAsStateWithLifecycle()
    val musicPlayback by viewModel.musicPlayback.collectAsStateWithLifecycle()
    val helmetMediaEvent by viewModel.helmetMediaEvent.collectAsStateWithLifecycle()
    val musicLibrary by viewModel.musicLibrary.collectAsStateWithLifecycle()
    val hasMediaListenerAccess by viewModel.hasMediaListenerAccess.collectAsStateWithLifecycle()
    val externalSessions by viewModel.externalSessions.collectAsStateWithLifecycle()
    val selectedMediaPackage by viewModel.selectedMediaPackage.collectAsStateWithLifecycle()
    val externalNowPlaying by viewModel.externalNowPlaying.collectAsStateWithLifecycle()
    val knownMusicApps by viewModel.knownMusicApps.collectAsStateWithLifecycle()
    val streamVolumePercent by viewModel.mediaStreamVolumePercent.collectAsStateWithLifecycle()
    val offlineRegions by viewModel.offlineRegions.collectAsStateWithLifecycle()
    val downloadingRegion by viewModel.downloadingRegion.collectAsStateWithLifecycle()
    val offlineDownloadProgress by viewModel.offlineDownloadProgress.collectAsStateWithLifecycle()
    val offlineDownloadError by viewModel.offlineDownloadError.collectAsStateWithLifecycle()
    val offlineTileVersion by viewModel.offlineTileVersion.collectAsStateWithLifecycle()
    val offlineTotalTiles by viewModel.offlineTotalTiles.collectAsStateWithLifecycle()
    val offlineCacheSizeKb by viewModel.offlineCacheSizeKb.collectAsStateWithLifecycle()
    val isDeviceOffline by viewModel.isDeviceOffline.collectAsStateWithLifecycle()
    val offlineTileLayerEnabled by viewModel.offlineTileLayerEnabled.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceCommandState.collectAsStateWithLifecycle()
    val predictions by viewModel.placePredictions.collectAsStateWithLifecycle()
    val selectedDest by viewModel.selectedDestination.collectAsStateWithLifecycle()
    val incomingCall by viewModel.incomingCall.collectAsStateWithLifecycle()
    val commsLogs by viewModel.commsLogs.collectAsStateWithLifecycle()
    val messageVoiceState by viewModel.messageVoiceState.collectAsStateWithLifecycle()
    val allTrips by viewModel.allTrips.collectAsStateWithLifecycle()
    val crashLogs by viewModel.recentCrashLogs.collectAsStateWithLifecycle()
    val isBatteryExempt by viewModel.isBatteryExempt.collectAsStateWithLifecycle()
    val notificationAccessEnabled by viewModel.notificationAccessEnabled.collectAsStateWithLifecycle()
    val isAutoDark by viewModel.isAutoDark.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.voiceNavEvents.collect { target ->
            when (target) {
                VoiceNavigationTarget.ToMaps -> navController.navigate(MapsRoute) { launchSingleTop = true }
                VoiceNavigationTarget.ToMusic -> navController.navigate(MusicRoute) { launchSingleTop = true }
                VoiceNavigationTarget.ToTrips -> navController.navigate(TripsRoute) { launchSingleTop = true }
                VoiceNavigationTarget.ToCalls -> navController.navigate(CallsRoute) { launchSingleTop = true }
                VoiceNavigationTarget.ToSettings -> navController.navigate(SettingsRoute) { launchSingleTop = true }
            }
        }
    }

    fun safePopBackStack() {
        if (navController.previousBackStackEntry != null) {
            navController.popBackStack()
        }
    }

    fun navigateWithPermissions(scope: FeaturePermissionScope, targetRoute: String, directAction: (() -> Unit)? = null) {
        val missing = missingPermissionsForScope(context, scope)
        if (missing.isEmpty()) {
            if (directAction != null) {
                directAction()
            } else {
                when (targetRoute) {
                    "maps" -> navController.navigate(MapsRoute) { launchSingleTop = true }
                    "music" -> navController.navigate(MusicRoute) { launchSingleTop = true }
                    "calls" -> navController.navigate(CallsRoute) { launchSingleTop = true }
                }
            }
        } else {
            navController.navigate(PermissionFlowRoute(scope.name, targetRoute)) {
                launchSingleTop = true
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = DashboardRoute,
            modifier = Modifier.fillMaxSize()
        ) {
            composable<DashboardRoute> {
                DashboardScreen(
                    rideState = rideState,
                    navState = navState,
                    settings = settings,
                    musicPlayback = musicPlayback,
                    externalNowPlaying = externalNowPlaying,
                    voiceState = voiceState,
                    isBatteryExempt = isBatteryExempt,
                    onToggleRide = {
                        if (rideState.isRiding) {
                            viewModel.stopRide()
                        } else {
                            navigateWithPermissions(FeaturePermissionScope.RIDE_TRACKING, "start_ride") {
                                viewModel.startRide()
                            }
                        }
                    },
                    onTriggerVoiceCommand = {
                        navigateWithPermissions(FeaturePermissionScope.VOICE_COMMAND, "voice_cmd") {
                            viewModel.triggerVoiceCommand()
                        }
                    },
                    onOpenMaps = { navigateWithPermissions(FeaturePermissionScope.MAPS, "maps") },
                    onOpenMusic = { navigateWithPermissions(FeaturePermissionScope.MUSIC, "music") },
                    onOpenCalls = { navigateWithPermissions(FeaturePermissionScope.CALLS, "calls") },
                    onOpenTrips = { navController.navigate(TripsRoute) { launchSingleTop = true } },
                    onOpenSettings = { navController.navigate(SettingsRoute) { launchSingleTop = true } },
                    onSosConfirmed = {
                        navigateWithPermissions(FeaturePermissionScope.SOS, "sos") {
                            viewModel.triggerManualSos()
                        }
                    },
                    onTogglePlayPause = { viewModel.dashboardPlayPause() },
                    onSkipNext = { viewModel.dashboardSkipNext() },
                    onRefreshStatuses = { viewModel.refreshSystemStatuses() },
                    onOpenCompletedTrip = { tripId ->
                        viewModel.dismissCompletedTripBanner()
                        navController.navigate(TripDetailRoute(tripId)) { launchSingleTop = true }
                    },
                    onDismissCompletedTrip = { viewModel.dismissCompletedTripBanner() }
                )
            }

            composable<PermissionFlowRoute> { entry ->
                val args = entry.toRoute<PermissionFlowRoute>()
                val scope = runCatching { FeaturePermissionScope.valueOf(args.featureScope) }
                    .getOrDefault(FeaturePermissionScope.MAPS)

                PermissionFlowScreen(
                    scope = scope,
                    onFinished = {
                        viewModel.refreshSystemStatuses()
                        when (args.nextRoute) {
                            "start_ride" -> {
                                viewModel.startRide()
                                safePopBackStack()
                            }
                            "enable_auto_ride" -> {
                                viewModel.setAutoStartEnabled(true)
                                safePopBackStack()
                            }
                            "voice_cmd" -> {
                                viewModel.triggerVoiceCommand()
                                safePopBackStack()
                            }
                            "voice_hands_free" -> {
                                viewModel.toggleHandsFreeVoice(true)
                                safePopBackStack()
                            }
                            "sos" -> {
                                viewModel.triggerManualSos()
                                safePopBackStack()
                            }
                            "maps" -> navController.navigate(MapsRoute) {
                                launchSingleTop = true
                                popUpTo<PermissionFlowRoute> { inclusive = true }
                            }
                            "music" -> navController.navigate(MusicRoute) {
                                launchSingleTop = true
                                popUpTo<PermissionFlowRoute> { inclusive = true }
                            }
                            "calls" -> navController.navigate(CallsRoute) {
                                launchSingleTop = true
                                popUpTo<PermissionFlowRoute> { inclusive = true }
                            }
                            else -> safePopBackStack()
                        }
                    },
                    onBack = { safePopBackStack() }
                )
            }

            composable<MapsRoute> {
                MapsScreen(
                    rideState = rideState,
                    navState = navState,
                    settings = settings,
                    voiceState = voiceState,
                    predictions = predictions,
                    selectedDestination = selectedDest,
                    offlineRegions = offlineRegions,
                    offlinePresets = viewModel.offlinePresets,
                    downloadingRegion = downloadingRegion,
                    offlineDownloadProgress = offlineDownloadProgress,
                    offlineDownloadError = offlineDownloadError,
                    offlineTileProvider = viewModel.offlineTileProvider,
                    offlineTileVersion = offlineTileVersion,
                    offlineTotalTiles = offlineTotalTiles,
                    offlineCacheSizeKb = offlineCacheSizeKb,
                    isDeviceOffline = isDeviceOffline,
                    offlineTileLayerEnabled = offlineTileLayerEnabled,
                    onStartLocationUpdates = { viewModel.startPassiveLocationUpdates() },
                    onStopLocationUpdates = { viewModel.stopPassiveLocationUpdates() },
                    onSearchQueryChange = { viewModel.searchPlaces(it) },
                    onSelectPrediction = { viewModel.selectPredictionAndNavigate(it) },
                    onNavigateToPlace = { viewModel.startRouteTo(it) },
                    onNavigateToCoordinates = { label, latLng -> viewModel.startRouteToCoordinates(label, latLng) },
                    onSaveHome = { viewModel.saveSelectedAsHome() },
                    onSaveWork = { viewModel.saveSelectedAsWork() },
                    onStopNavigation = { viewModel.stopNavigation() },
                    onDownloadOfflinePreset = { preset ->
                        viewModel.downloadOfflineRegion(preset.name, preset.lat, preset.lng, preset.radiusKm)
                    },
                    onDownloadCurrentAreaOffline = { viewModel.downloadCurrentAreaOffline() },
                    onDownloadMapAreaOffline = { lat, lng, radiusKm, name ->
                        viewModel.downloadMapAreaOffline(lat, lng, radiusKm, name)
                    },
                    onCancelOfflineDownload = { viewModel.cancelOfflineDownload() },
                    onClearOfflineDownloadError = { viewModel.clearOfflineDownloadError() },
                    onToggleOfflineTileLayer = { viewModel.toggleOfflineTileLayer() },
                    onDeleteOfflineRegion = { viewModel.deleteOfflineRegion(it) },
                    onClearAllOfflineRegions = { viewModel.clearAllOfflineRegions() },
                    onTriggerVoiceCommand = {
                        navigateWithPermissions(FeaturePermissionScope.VOICE_COMMAND, "voice_cmd") {
                            viewModel.triggerVoiceCommand()
                        }
                    },
                    media3Player = media3Controller,
                    musicPlayback = musicPlayback,
                    externalNowPlaying = externalNowPlaying,
                    onOpenMusicLibrary = { navigateWithPermissions(FeaturePermissionScope.MUSIC, "music") },
                    onMediaPlayPause = { viewModel.dashboardPlayPause() },
                    onMediaSkipNext = { viewModel.dashboardSkipNext() },
                    onMediaSkipPrevious = { viewModel.dashboardSkipPrevious() },
                    onBack = { safePopBackStack() }
                )
            }

            composable<MusicRoute> {
                MusicScreen(
                    playback = musicPlayback,
                    library = musicLibrary,
                    voiceState = voiceState,
                    hasMediaListenerAccess = hasMediaListenerAccess,
                    externalSessions = externalSessions,
                    selectedMediaPackage = selectedMediaPackage,
                    externalNowPlaying = externalNowPlaying,
                    knownMusicApps = knownMusicApps,
                    streamVolumePercent = streamVolumePercent,
                    onRefreshLibrary = {
                        viewModel.refreshMusicLibrary()
                        viewModel.refreshSystemStatuses()
                    },
                    onPlayTracks = { tracks, idx -> viewModel.playTracks(tracks, idx) },
                    onTogglePlayPause = { viewModel.togglePlayPause() },
                    onSkipNext = { viewModel.skipNext() },
                    onSkipPrevious = { viewModel.skipPrevious() },
                    onSeekTo = { viewModel.seekTo(it) },
                    onAdjustVolume = { viewModel.adjustVolume(it) },
                    onSelectExternalSession = { viewModel.selectExternalMusicSession(it) },
                    onExternalPlayPause = { viewModel.externalPlayPause() },
                    onExternalSkipNext = { viewModel.externalSkipNext() },
                    onExternalSkipPrevious = { viewModel.externalSkipPrevious() },
                    onExternalSeekTo = { viewModel.externalSeekTo(it) },
                    onAdjustStreamVolume = { viewModel.adjustMediaStreamVolume(it) },
                    onGrantMediaAccess = { viewModel.openNotificationAccessForMedia(context) },
                    onOpenMusicApp = { pkg -> viewModel.openOrInstallMusicApp(context, pkg) },
                    onTriggerVoiceCommand = {
                        navigateWithPermissions(FeaturePermissionScope.VOICE_COMMAND, "voice_cmd") {
                            viewModel.triggerVoiceCommand()
                        }
                    },
                    onBack = { safePopBackStack() }
                )
            }

            composable<CallsRoute> {
                CallsMessagesScreen(
                    settings = settings,
                    notificationAccessEnabled = notificationAccessEnabled,
                    voiceState = messageVoiceState,
                    logs = commsLogs,
                    onSetReadMessages = { viewModel.setReadMessagesEnabled(it) },
                    onSetPrivacySenderOnly = { viewModel.setPrivacySenderOnly(it) },
                    onSetAutoReplyMissedCalls = { viewModel.setAutoReplyMissedCalls(it) },
                    onRefreshStatuses = { viewModel.refreshSystemStatuses() },
                    onBack = { safePopBackStack() }
                )
            }

            composable<TripsRoute> {
                TripsScreen(
                    trips = allTrips,
                    settings = settings,
                    onOpenTrip = { tripId -> navController.navigate(TripDetailRoute(tripId)) { launchSingleTop = true } },
                    onExportTripGpx = { tripId, uri -> viewModel.exportTripGpxToUri(tripId, uri) },
                    onDeleteTripWithBackup = { tripId -> viewModel.deleteTripWithBackup(tripId) },
                    onUndoDeleteTrip = { viewModel.undoLastDeletedTrip() },
                    onExportAllZip = { uri -> viewModel.exportAllTripsZipToUri(uri) },
                    onOpenSettings = { navController.navigate(SettingsRoute) { launchSingleTop = true } },
                    onBack = { safePopBackStack() }
                )
            }

            composable<TripDetailRoute> { entry ->
                val route = entry.toRoute<TripDetailRoute>()
                val trip by viewModel.observeTrip(route.tripId).collectAsStateWithLifecycle(initialValue = null)
                val points by viewModel.observeTripPoints(route.tripId).collectAsStateWithLifecycle(initialValue = emptyList())
                TripDetailScreen(
                    trip = trip,
                    points = points,
                    settings = settings,
                    onExportGpx = { uri -> viewModel.exportTripGpxToUri(route.tripId, uri) },
                    onShareGpxIntent = { viewModel.createShareGpxChooserIntent(route.tripId) },
                    onDeleteTrip = { viewModel.deleteTrip(route.tripId) },
                    onBack = { safePopBackStack() }
                )
            }

            composable<SettingsRoute> {
                SettingsScreen(
                    settings = settings,
                    isBatteryExempt = isBatteryExempt,
                    handsFreeVoiceEnabled = voiceState.handsFreeEnabled,
                    isAutoDark = isAutoDark,
                    onSetUnit = { viewModel.setSpeedUnit(it) },
                    onSetKeepScreenOn = { viewModel.setKeepScreenOn(it) },
                    onSetBrightnessMode = { viewModel.setBrightnessMode(it) },
                    onSetAvoidTollsAndHighways = { viewModel.setAvoidTollsAndHighways(it) },
                    onSetAutoStartEnabled = { enabled ->
                        if (enabled) {
                            navigateWithPermissions(FeaturePermissionScope.AUTO_RIDE, "enable_auto_ride") {
                                viewModel.setAutoStartEnabled(true)
                            }
                        } else {
                            viewModel.setAutoStartEnabled(false)
                        }
                    },
                    onSetAutoStartSpeedKmh = { viewModel.setAutoStartSpeedKmh(it) },
                    onSetAutoStopMinutes = { viewModel.setAutoStopMinutes(it) },
                    onSetSpeedAlertKmh = { viewModel.setSpeedAlertKmh(it) },
                    onRequestAutoRidePermissions = {
                        navController.navigate(PermissionFlowRoute(FeaturePermissionScope.AUTO_RIDE.name, "enable_auto_ride")) {
                            launchSingleTop = true
                        }
                    },
                    onSetHandsFreeVoice = { enabled ->
                        if (enabled) {
                            navigateWithPermissions(FeaturePermissionScope.VOICE_COMMAND, "voice_hands_free") {
                                viewModel.toggleHandsFreeVoice(true)
                            }
                        } else {
                            viewModel.toggleHandsFreeVoice(false)
                        }
                    },
                    onSetCrashDetectionEnabled = { viewModel.setCrashDetectionEnabled(it) },
                    onSetCrashCountdownSeconds = { viewModel.setCrashCountdownSeconds(it) },
                    onSetCrashTestMode = { viewModel.setCrashTestMode(it) },
                    onSetCrashSensitivity = { viewModel.setCrashSensitivity(it) },
                    onRequestSosPermissions = {
                        navController.navigate(PermissionFlowRoute(FeaturePermissionScope.SOS.name, "sos_permissions")) {
                            launchSingleTop = true
                        }
                    },
                    onUpdateOdometer = { odom, interval, reset ->
                        viewModel.updateOdometer(odom, interval, reset)
                    },
                    onSimulateCrashTest = { viewModel.simulateCrashTest() },
                    onOpenEmergencyContacts = { navController.navigate(EmergencyContactsRoute) { launchSingleTop = true } },
                    onBack = { safePopBackStack() }
                )
            }

            composable<EmergencyContactsRoute> {
                EmergencyContactsScreen(
                    contacts = settings.emergencyContacts,
                    crashLogs = crashLogs,
                    onAddContact = { viewModel.addEmergencyContact(it) },
                    onRemoveContact = { viewModel.removeEmergencyContact(it) },
                    onBack = { safePopBackStack() }
                )
            }
        }

        RideModeOverlayHost(
            navController = navController,
            viewModel = viewModel,
            onNavigateWithPermissions = { scope, route ->
                navigateWithPermissions(scope, route)
            }
        )
    }
}

@Composable
private fun RideModeOverlayHost(
    navController: NavHostController,
    viewModel: RideModeViewModel,
    onNavigateWithPermissions: (FeaturePermissionScope, String) -> Unit
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val rideState by viewModel.rideState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val media3Controller by viewModel.media3Controller.collectAsStateWithLifecycle()
    val musicPlayback by viewModel.musicPlayback.collectAsStateWithLifecycle()
    val helmetMediaEvent by viewModel.helmetMediaEvent.collectAsStateWithLifecycle()
    val externalNowPlaying by viewModel.externalNowPlaying.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceCommandState.collectAsStateWithLifecycle()
    val incomingCall by viewModel.incomingCall.collectAsStateWithLifecycle()

    val currentDest = backStackEntry?.destination
    val onPrimarySpeedScreen = currentDest == null ||
        currentDest.hasRoute<DashboardRoute>() ||
        currentDest.hasRoute<MapsRoute>() ||
        currentDest.hasRoute<PermissionFlowRoute>()
    val onMusicScreen = currentDest?.hasRoute<MusicRoute>() == true

    Box(modifier = Modifier.fillMaxSize()) {
        if (rideState.isRiding && !onPrimarySpeedScreen) {
            FloatingRideSpeedometerOverlay(
                rideState = rideState,
                settings = settings
            )
        }
        val hasActiveMediaSession = musicPlayback.queueCount > 0 || externalNowPlaying != null
        if (!onPrimarySpeedScreen && !onMusicScreen && (rideState.isRiding || hasActiveMediaSession)) {
            FloatingMediaPlaybackOverlay(
                player = media3Controller,
                playback = musicPlayback,
                externalNowPlaying = externalNowPlaying,
                helmetEvent = helmetMediaEvent,
                dockAtTopEnd = false,
                initialExpanded = false,
                onOpenMusicLibrary = { onNavigateWithPermissions(FeaturePermissionScope.MUSIC, "music") },
                onPlayPauseFallback = { viewModel.dashboardPlayPause() },
                onSkipNextFallback = { viewModel.dashboardSkipNext() },
                onSkipPreviousFallback = { viewModel.dashboardSkipPrevious() }
            )
        }

        VoiceCommandFeedbackOverlay(
            voiceState = voiceState,
            topClearanceDp = if (currentDest?.hasRoute<MapsRoute>() == true) 104.dp else 14.dp,
            onStopListening = { viewModel.stopVoiceListening() },
            onDismissConfirmation = { viewModel.dismissVoiceConfirmation() }
        )

        if (incomingCall.isRinging) {
            IncomingCallOverlay(
                callState = incomingCall,
                onAnswer = { viewModel.answerIncomingCall() },
                onDecline = { viewModel.declineIncomingCall() }
            )
        }

        if (rideState.isCrashAlertActive) {
            CrashAlertOverlay(
                rideState = rideState,
                emergencyContactCount = settings.emergencyContacts.size,
                onCancelByButton = { viewModel.cancelCrashAlert(byVoice = false) },
                onCancelByVoice = { viewModel.cancelCrashAlert(byVoice = true) },
                onSendSosNow = { viewModel.sendSosNow() }
            )
        }
    }
}
