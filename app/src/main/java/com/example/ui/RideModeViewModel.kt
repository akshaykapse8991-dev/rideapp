package com.example.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.location.Geocoder
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.RideModeApp
import com.example.comms.CommsLogEntry
import com.example.comms.IncomingCallUiState
import com.example.comms.MessageVoiceState
import com.example.data.BrightnessMode
import com.example.data.CrashSensitivity
import com.example.data.EmergencyContact
import com.example.data.GpxExporter
import com.example.data.OfflineRegion
import com.example.data.OfflineTileDownloadProgress
import com.example.data.RideSettings
import com.example.data.SavedPlace
import com.example.data.SolarTwilightCalculator
import com.example.data.SpeedUnit
import com.example.data.db.CrashLogEntity
import com.example.data.db.TripEntity
import com.example.data.db.TripPointEntity
import com.example.music.ActiveMediaSession
import com.example.music.AudioTrack
import com.example.music.ExternalNowPlaying
import com.example.music.HelmetMediaEvent
import com.example.music.HelmetMediaEventBus
import com.example.music.HelmetMediaSessionBridge
import com.example.music.KnownMusicApp
import com.example.music.MusicLibrary
import com.example.music.MusicPlaybackState
import com.example.music.RideMediaService
import com.example.nav.NavAppLauncher
import com.example.nav.NavState
import com.example.ride.RideService
import com.example.ride.RideState
import com.example.voice.RideVoiceCommandService
import com.example.voice.VoiceAction
import com.example.voice.VoiceCommandCategory
import com.example.voice.VoiceCommandUiState
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.TileProvider
import com.google.android.libraries.places.api.Places
import com.google.android.libraries.places.api.model.Place
import com.google.android.libraries.places.api.net.FetchPlaceRequest
import com.google.android.libraries.places.api.net.FindAutocompletePredictionsRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale

data class PlacePredictionItem(
    val placeId: String,
    val primaryText: String,
    val secondaryText: String,
    val savedPlace: SavedPlace? = null
)

sealed interface VoiceNavigationTarget {
    data object ToMaps : VoiceNavigationTarget
    data object ToMusic : VoiceNavigationTarget
    data object ToTrips : VoiceNavigationTarget
    data object ToCalls : VoiceNavigationTarget
    data object ToSettings : VoiceNavigationTarget
}

class RideModeViewModel(application: android.app.Application) : AndroidViewModel(application) {

    private val app = application as RideModeApp

    val rideState: StateFlow<RideState> = app.rideRepository.rideState
    val navState: StateFlow<NavState> = app.navigationEngine.navState
    val settings: StateFlow<RideSettings> = app.preferencesRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, RideSettings())

    // Local + External Music States
    val media3Controller: StateFlow<androidx.media3.session.MediaController?> = app.musicControllerHolder.mediaController
    val musicPlayback: StateFlow<MusicPlaybackState> = app.musicControllerHolder.playbackState
    val helmetMediaEvent: StateFlow<HelmetMediaEvent?> = HelmetMediaEventBus.events
    val hasMediaListenerAccess: StateFlow<Boolean> = app.mediaControllerHub.hasNotificationAccess
    val externalSessions: StateFlow<List<ActiveMediaSession>> = app.mediaControllerHub.sessions
    val selectedMediaPackage: StateFlow<String?> = app.mediaControllerHub.selectedPackage
    val externalNowPlaying: StateFlow<ExternalNowPlaying?> = app.mediaControllerHub.nowPlaying
    val knownMusicApps: StateFlow<List<KnownMusicApp>> = app.mediaControllerHub.knownApps
    val mediaStreamVolumePercent: StateFlow<Int> = app.mediaControllerHub.streamVolumePercent

    // Offline Geographic Regions & Map Tiles
    val offlineRegions: StateFlow<List<OfflineRegion>> = app.offlineRegionRepository.regions
    val downloadingRegion: StateFlow<String?> = app.offlineRegionRepository.isDownloadingRegion
    val offlineDownloadProgress: StateFlow<OfflineTileDownloadProgress?> = app.offlineRegionRepository.downloadProgress
    val offlineDownloadError: StateFlow<String?> = app.offlineRegionRepository.downloadError
    val offlineTileVersion: StateFlow<Int> = app.offlineRegionRepository.tileVersion
    val offlineTotalTiles: StateFlow<Int> = app.offlineRegionRepository.totalTileCount
    val offlineCacheSizeKb: StateFlow<Int> = app.offlineRegionRepository.totalCacheSizeKb
    val offlinePresets = app.offlineRegionRepository.presets
    val offlineTileProvider: TileProvider get() = app.offlineRegionRepository.tileProvider
    val isDeviceOffline: StateFlow<Boolean> = app.networkStatusMonitor.isOffline

    private val _offlineTileLayerEnabled = MutableStateFlow(false)
    val offlineTileLayerEnabled: StateFlow<Boolean> = _offlineTileLayerEnabled.asStateFlow()

    private var offlineDownloadJob: Job? = null

    val incomingCall: StateFlow<IncomingCallUiState> = app.rideCallManager.incomingCall
    val commsLogs: StateFlow<List<CommsLogEntry>> = app.rideCallManager.logs
    val messageVoiceState: StateFlow<MessageVoiceState> = app.commsCoordinator.voiceState

    val allTrips: StateFlow<List<TripEntity>> = app.tripRepository.allTrips
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recentCrashLogs: StateFlow<List<CrashLogEntity>> = app.tripRepository.recentCrashLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _musicLibrary = MutableStateFlow(MusicLibrary())
    val musicLibrary: StateFlow<MusicLibrary> = _musicLibrary.asStateFlow()

    private val _placePredictions = MutableStateFlow<List<PlacePredictionItem>>(emptyList())
    val placePredictions: StateFlow<List<PlacePredictionItem>> = _placePredictions.asStateFlow()

    private val _selectedDestination = MutableStateFlow<SavedPlace?>(null)
    val selectedDestination: StateFlow<SavedPlace?> = _selectedDestination.asStateFlow()

    private val _isBatteryExempt = MutableStateFlow(checkBatteryExempt())
    val isBatteryExempt: StateFlow<Boolean> = _isBatteryExempt.asStateFlow()

    private val _notificationAccessEnabled = MutableStateFlow(app.commsCoordinator.isNotificationAccessEnabled())
    val notificationAccessEnabled: StateFlow<Boolean> = _notificationAccessEnabled.asStateFlow()

    private val _voiceCommandState = MutableStateFlow(VoiceCommandUiState())
    val voiceCommandState: StateFlow<VoiceCommandUiState> = _voiceCommandState.asStateFlow()

    private val _voiceNavEvents = MutableSharedFlow<VoiceNavigationTarget>(extraBufferCapacity = 4)
    val voiceNavEvents: SharedFlow<VoiceNavigationTarget> = _voiceNavEvents.asSharedFlow()

    private val _isAutoDark = MutableStateFlow(
        SolarTwilightCalculator.isNightTime(0.0, 0.0, hasLocationFix = false)
    )
    val isAutoDark: StateFlow<Boolean> = _isAutoDark.asStateFlow()

    private var lastDeletedTripBackup: Pair<TripEntity, List<TripPointEntity>>? = null

    private val passiveFusedClient = LocationServices.getFusedLocationProviderClient(app)
    private var isPassiveLocationActive = false
    private val passiveLocationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            if (app.rideRepository.rideState.value.isRiding) return
            val speedMps = if (loc.hasSpeed()) loc.speed.coerceAtLeast(0f) else 0f
            app.rideRepository.updateState { current ->
                current.copy(
                    speedMps = speedMps,
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    hasLocationFix = true,
                    gpsAccuracyM = if (loc.hasAccuracy()) loc.accuracy else current.gpsAccuracyM,
                    bearing = if (loc.hasBearing()) loc.bearing else current.bearing
                )
            }
        }
    }

    private var voiceService: RideVoiceCommandService? = null
    private var voiceStateJob: Job? = null
    private var voiceActionJob: Job? = null
    private var isVoiceServiceBound = false

    private val voiceServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? RideVoiceCommandService.LocalBinder ?: return
            val svc = binder.getService()
            voiceService = svc
            voiceStateJob?.cancel()
            voiceActionJob?.cancel()
            voiceStateJob = viewModelScope.launch {
                svc.uiState.collect { _voiceCommandState.value = it }
            }
            voiceActionJob = viewModelScope.launch {
                svc.parsedActions.collect { executeVoiceAction(it) }
            }
            viewModelScope.launch {
                val hasMic = ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                val savedHandsFree = app.preferencesRepository.settingsFlow.first().handsFreeVoiceEnabled
                if (hasMic && savedHandsFree && !svc.uiState.value.handsFreeEnabled) {
                    svc.setHandsFreeEnabled(true)
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            voiceService = null
            voiceStateJob?.cancel()
            voiceActionJob?.cancel()
        }
    }

    init {
        app.musicControllerHolder.connectIfNeeded()
        if (app.localMusicRepository.hasMediaPermission()) {
            refreshMusicLibrary()
        }
        bindVoiceService()
        startSolarTwilightObserver()
    }

    private fun startSolarTwilightObserver() {
        viewModelScope.launch {
            while (isActive) {
                val r = rideState.value
                _isAutoDark.value = SolarTwilightCalculator.isNightTime(
                    latitude = r.latitude,
                    longitude = r.longitude,
                    hasLocationFix = r.hasLocationFix
                )
                delay(60_000L)
            }
        }
        viewModelScope.launch {
            rideState.collect { r ->
                _isAutoDark.value = SolarTwilightCalculator.isNightTime(
                    latitude = r.latitude,
                    longitude = r.longitude,
                    hasLocationFix = r.hasLocationFix
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startPassiveLocationUpdates() {
        if (isPassiveLocationActive || rideState.value.isRiding) return
        val hasFine = ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return

        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(500L)
            .build()
        runCatching {
            passiveFusedClient.requestLocationUpdates(req, passiveLocationCallback, Looper.getMainLooper())
            isPassiveLocationActive = true
        }
    }

    fun stopPassiveLocationUpdates() {
        if (!isPassiveLocationActive) return
        runCatching { passiveFusedClient.removeLocationUpdates(passiveLocationCallback) }
        isPassiveLocationActive = false
    }

    private fun bindVoiceService() {
        val intent = Intent(app, RideVoiceCommandService::class.java)
        runCatching {
            isVoiceServiceBound = app.bindService(intent, voiceServiceConnection, Context.BIND_AUTO_CREATE)
        }
    }

    override fun onCleared() {
        stopPassiveLocationUpdates()
        if (isVoiceServiceBound) {
            runCatching { app.unbindService(voiceServiceConnection) }
            isVoiceServiceBound = false
        }
        super.onCleared()
    }

    fun refreshSystemStatuses() {
        _isBatteryExempt.value = checkBatteryExempt()
        _notificationAccessEnabled.value = app.commsCoordinator.isNotificationAccessEnabled()
        app.rideCallManager.registerIfPermitted()
        app.mediaControllerHub.refreshSessions()
    }

    private fun checkBatteryExempt(): Boolean {
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(app.packageName)
    }

    // Voice Command actions
    fun triggerVoiceCommand() {
        val svc = voiceService ?: return
        if (svc.uiState.value.isListening) {
            svc.stopListening()
        } else {
            svc.startSingleCommand()
        }
    }

    fun stopVoiceListening() {
        voiceService?.stopListening()
    }

    fun dismissVoiceConfirmation() {
        voiceService?.dismissConfirmation()
    }

    fun toggleHandsFreeVoice(enabled: Boolean) {
        viewModelScope.launch {
            app.preferencesRepository.setHandsFreeVoiceEnabled(enabled)
        }
        voiceService?.setHandsFreeEnabled(enabled)
    }

    private suspend fun executeVoiceAction(action: VoiceAction) {
        val transcript = _voiceCommandState.value.lastTranscript
        when (action) {
            VoiceAction.NavigateHome -> {
                val home = app.preferencesRepository.settingsFlow.first().homePlace
                if (home != null) {
                    startRouteTo(home)
                    voiceService?.reportConfirmation(
                        category = VoiceCommandCategory.NAVIGATION,
                        label = "NAVIGATING • ${home.name}",
                        transcript = transcript
                    )
                    _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMaps)
                } else {
                    voiceService?.reportConfirmation(
                        category = VoiceCommandCategory.ERROR,
                        label = "HOME ADDRESS NOT SAVED",
                        transcript = transcript,
                        isError = true
                    )
                    app.voiceNavigator.speakPriority("Home address is not saved yet.")
                    _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMaps)
                }
            }
            VoiceAction.NavigateWork -> {
                val work = app.preferencesRepository.settingsFlow.first().workPlace
                if (work != null) {
                    startRouteTo(work)
                    voiceService?.reportConfirmation(
                        category = VoiceCommandCategory.NAVIGATION,
                        label = "NAVIGATING • ${work.name}",
                        transcript = transcript
                    )
                    _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMaps)
                } else {
                    voiceService?.reportConfirmation(
                        category = VoiceCommandCategory.ERROR,
                        label = "WORK ADDRESS NOT SAVED",
                        transcript = transcript,
                        isError = true
                    )
                    app.voiceNavigator.speakPriority("Work address is not saved yet.")
                    _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMaps)
                }
            }
            is VoiceAction.NavigateToPlace -> {
                navigateByVoiceQuery(action.query)
            }
            is VoiceAction.LaunchExternalNav -> {
                val navDest = navState.value.destinationLatLng
                val saved = selectedDestination.value ?: app.preferencesRepository.settingsFlow.first().homePlace
                val latLng = navDest ?: saved?.let { LatLng(it.lat, it.lng) }
                val destName = if (navDest != null) navState.value.destinationName else (saved?.name ?: "Destination")
                if (latLng == null) {
                    voiceService?.reportConfirmation(
                        category = VoiceCommandCategory.ERROR,
                        label = "NO DESTINATION SET",
                        transcript = transcript,
                        isError = true
                    )
                    app.voiceNavigator.speakPriority("Say a destination first, like Navigate home or Ride to a place.")
                    _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMaps)
                } else {
                    val installed = NavAppLauncher.discoverInstalledNavApps(app, latLng.latitude, latLng.longitude, destName)
                    val target = action.preferredApp?.let { pkg ->
                        installed.firstOrNull { it.packageName == pkg }
                    } ?: installed.firstOrNull()
                    if (target != null && NavAppLauncher.launchApp(app, target)) {
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.NAVIGATION,
                            label = "OPENED ${target.label.uppercase(Locale.US)} • $destName",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("Opening ${target.label} to $destName.")
                    } else {
                        val requestedLabel = when (action.preferredApp) {
                            "com.waze" -> "Waze"
                            "com.google.android.apps.maps" -> "Google Maps"
                            else -> "an external maps app"
                        }
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.NAVIGATION,
                            label = "USING IN-APP MAPS • $destName",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("$requestedLabel is not installed. Showing in-app maps.")
                        _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMaps)
                    }
                }
            }
            VoiceAction.SpeakNavStatus -> {
                val ns = navState.value
                if (ns.isNavigating) {
                    val distText = if (ns.distanceToTurnMeters >= 1000) {
                        String.format(Locale.US, "%.1f kilometers", ns.distanceToTurnMeters / 1000.0)
                    } else {
                        "${ns.distanceToTurnMeters} meters"
                    }
                    val etaPart = if (ns.eta.isNotBlank() && ns.eta != "--") "ETA ${ns.eta}." else ""
                    voiceService?.reportConfirmation(
                        category = VoiceCommandCategory.NAVIGATION,
                        label = "ETA ${ns.eta} • ${ns.nextInstruction}",
                        transcript = transcript
                    )
                    app.voiceNavigator.speakPriority("$etaPart In $distText, ${ns.nextInstruction}".trim())
                } else {
                    voiceService?.reportConfirmation(
                        category = VoiceCommandCategory.NAVIGATION,
                        label = "NO ACTIVE ROUTE",
                        transcript = transcript
                    )
                    app.voiceNavigator.speakPriority("No active navigation route.")
                }
            }
            VoiceAction.OpenMaps -> {
                voiceService?.reportConfirmation(
                    category = VoiceCommandCategory.NAVIGATION,
                    label = "OPENING MAPS",
                    transcript = transcript
                )
                app.voiceNavigator.speakPriority("Opening maps.")
                _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMaps)
            }
            VoiceAction.StopNavigation -> {
                stopNavigation()
                voiceService?.reportConfirmation(
                    category = VoiceCommandCategory.NAVIGATION,
                    label = "NAVIGATION STOPPED",
                    transcript = transcript
                )
                app.voiceNavigator.speakPriority("Navigation ended.")
            }
            VoiceAction.PlayMusic -> {
                val ext = externalNowPlaying.value
                if (ext != null) {
                    if (!ext.isPlaying) {
                        app.mediaControllerHub.playPause()
                    }
                    voiceService?.reportConfirmation(
                        category = VoiceCommandCategory.MEDIA,
                        label = "PLAYING • ${ext.title}",
                        transcript = transcript
                    )
                    app.voiceNavigator.speakPriority("Playing ${ext.appName}.")
                } else {
                    val playback = musicPlayback.value
                    if (playback.queueCount == 0) {
                        val lib = withContext(Dispatchers.IO) {
                            app.localMusicRepository.loadLibrary()
                        }
                        _musicLibrary.value = lib
                        if (lib.songs.isNotEmpty()) {
                            playTracks(lib.songs, 0)
                            voiceService?.reportConfirmation(
                                category = VoiceCommandCategory.MEDIA,
                                label = "PLAYING • ${lib.songs.first().title}",
                                transcript = transcript
                            )
                            app.voiceNavigator.speakPriority("Playing music.")
                        } else {
                            voiceService?.reportConfirmation(
                                category = VoiceCommandCategory.MEDIA,
                                label = "OPENING MUSIC APPS",
                                transcript = transcript
                            )
                            app.voiceNavigator.speakPriority("Opening music apps.")
                            _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMusic)
                        }
                    } else {
                        if (!playback.isPlaying) {
                            togglePlayPause()
                        }
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.MEDIA,
                            label = "PLAYING • ${playback.currentTitle}",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("Resuming music.")
                    }
                }
            }
            is VoiceAction.PlayTrackQuery -> {
                val query = action.query.trim()
                val queryLower = query.lowercase(Locale.US)
                val lib = withContext(Dispatchers.IO) {
                    app.localMusicRepository.loadLibrary()
                }
                _musicLibrary.value = lib
                val idx = lib.songs.indexOfFirst { track ->
                    track.title.lowercase(Locale.US).contains(queryLower) ||
                        track.artist.lowercase(Locale.US).contains(queryLower) ||
                        track.album.lowercase(Locale.US).contains(queryLower)
                }
                if (idx >= 0) {
                    playTracks(lib.songs, idx)
                    val matched = lib.songs[idx]
                    voiceService?.reportConfirmation(
                        category = VoiceCommandCategory.MEDIA,
                        label = "PLAYING • ${matched.title}",
                        transcript = transcript
                    )
                    app.voiceNavigator.speakPriority("Playing ${matched.title} by ${matched.artist}.")
                } else if (externalNowPlaying.value != null) {
                    val ext = externalNowPlaying.value!!
                    if (!ext.isPlaying) {
                        app.mediaControllerHub.playPause()
                    }
                    voiceService?.reportConfirmation(
                        category = VoiceCommandCategory.MEDIA,
                        label = "RESUMING • ${ext.appName}",
                        transcript = transcript
                    )
                    app.voiceNavigator.speakPriority("Could not find $query in local library. Resuming ${ext.appName}.")
                } else {
                    voiceService?.reportConfirmation(
                        category = VoiceCommandCategory.ERROR,
                        label = "TRACK NOT FOUND: $query",
                        transcript = transcript,
                        isError = true
                    )
                    app.voiceNavigator.speakPriority("Could not find $query in your music library.")
                    _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMusic)
                }
            }
            VoiceAction.PauseMusic -> {
                val ext = externalNowPlaying.value
                val local = musicPlayback.value
                when {
                    ext?.isPlaying == true -> {
                        app.mediaControllerHub.playPause()
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.MEDIA,
                            label = "PAUSED • ${ext.title}",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("Music paused.")
                    }
                    local.isPlaying -> {
                        togglePlayPause()
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.MEDIA,
                            label = "PAUSED • ${local.currentTitle}",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("Music paused.")
                    }
                    else -> {
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.MEDIA,
                            label = "PLAYBACK ALREADY PAUSED",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("Nothing is playing right now.")
                    }
                }
            }
            VoiceAction.NextTrack -> {
                val ext = externalNowPlaying.value
                val local = musicPlayback.value
                when {
                    local.isPlaying || (ext == null && local.queueCount > 0) -> {
                        skipNext()
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.MEDIA,
                            label = "SKIPPED TO NEXT TRACK",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("Next track.")
                    }
                    ext != null -> {
                        externalSkipNext()
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.MEDIA,
                            label = "NEXT • ${ext.appName}",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("Next track.")
                    }
                    else -> {
                        val lib = withContext(Dispatchers.IO) {
                            app.localMusicRepository.loadLibrary()
                        }
                        _musicLibrary.value = lib
                        if (lib.songs.isNotEmpty()) {
                            playTracks(lib.songs, 0)
                            voiceService?.reportConfirmation(
                                category = VoiceCommandCategory.MEDIA,
                                label = "PLAYING • ${lib.songs.first().title}",
                                transcript = transcript
                            )
                            app.voiceNavigator.speakPriority("Playing ${lib.songs.first().title}.")
                        } else {
                            voiceService?.reportConfirmation(
                                category = VoiceCommandCategory.ERROR,
                                label = "NO ACTIVE MUSIC QUEUE",
                                transcript = transcript,
                                isError = true
                            )
                            app.voiceNavigator.speakPriority("Open a music app or add songs first.")
                        }
                    }
                }
            }
            VoiceAction.PreviousTrack -> {
                val ext = externalNowPlaying.value
                val local = musicPlayback.value
                when {
                    local.isPlaying || (ext == null && local.queueCount > 0) -> {
                        skipPrevious()
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.MEDIA,
                            label = "PREVIOUS TRACK",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("Previous track.")
                    }
                    ext != null -> {
                        externalSkipPrevious()
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.MEDIA,
                            label = "PREVIOUS • ${ext.appName}",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("Previous track.")
                    }
                    else -> {
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.ERROR,
                            label = "NO ACTIVE MUSIC QUEUE",
                            transcript = transcript,
                            isError = true
                        )
                        app.voiceNavigator.speakPriority("Nothing is playing right now.")
                    }
                }
            }
            VoiceAction.VolumeUp -> {
                if (externalNowPlaying.value != null && !musicPlayback.value.isPlaying) {
                    adjustMediaStreamVolume(+2)
                } else {
                    adjustVolume(+15)
                }
                voiceService?.reportConfirmation(
                    category = VoiceCommandCategory.MEDIA,
                    label = "VOLUME UP",
                    transcript = transcript
                )
                app.voiceNavigator.speakPriority("Volume up.")
            }
            VoiceAction.VolumeDown -> {
                if (externalNowPlaying.value != null && !musicPlayback.value.isPlaying) {
                    adjustMediaStreamVolume(-2)
                } else {
                    adjustVolume(-15)
                }
                voiceService?.reportConfirmation(
                    category = VoiceCommandCategory.MEDIA,
                    label = "VOLUME DOWN",
                    transcript = transcript
                )
                app.voiceNavigator.speakPriority("Volume down.")
            }
            VoiceAction.SpeakNowPlaying -> {
                val local = musicPlayback.value
                val external = externalNowPlaying.value
                when {
                    local.isPlaying || (external == null && local.queueCount > 0) -> {
                        val artistPart = if (local.currentArtist.isNotBlank()) " by ${local.currentArtist}" else ""
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.MEDIA,
                            label = "${local.currentTitle} • ${local.currentArtist}",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("Playing ${local.currentTitle}$artistPart.")
                    }
                    external != null -> {
                        val artistPart = if (external.artist.isNotBlank()) " by ${external.artist}" else ""
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.MEDIA,
                            label = "${external.title} • ${external.appName}",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("${external.appName}: ${external.title}$artistPart.")
                    }
                    else -> {
                        voiceService?.reportConfirmation(
                            category = VoiceCommandCategory.MEDIA,
                            label = "NOTHING PLAYING",
                            transcript = transcript
                        )
                        app.voiceNavigator.speakPriority("Nothing is playing right now.")
                    }
                }
            }
            VoiceAction.OpenMusic -> {
                voiceService?.reportConfirmation(
                    category = VoiceCommandCategory.MEDIA,
                    label = "OPENING MUSIC",
                    transcript = transcript
                )
                app.voiceNavigator.speakPriority("Opening music.")
                _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMusic)
            }
            VoiceAction.TriggerSos -> {
                voiceService?.reportConfirmation(
                    category = VoiceCommandCategory.SAFETY,
                    label = "SOS EMERGENCY TRIGGERED",
                    transcript = transcript
                )
                app.voiceNavigator.speakPriority("Triggering SOS alert.")
                triggerManualSos()
            }
            VoiceAction.StartRide -> {
                startRide()
                voiceService?.reportConfirmation(
                    category = VoiceCommandCategory.SYSTEM,
                    label = "RIDE TRACKING STARTED",
                    transcript = transcript
                )
                app.voiceNavigator.speakPriority("Ride tracking started.")
            }
            VoiceAction.StopRide -> {
                stopRide()
                voiceService?.reportConfirmation(
                    category = VoiceCommandCategory.SYSTEM,
                    label = "RIDE TRACKING STOPPED",
                    transcript = transcript
                )
                app.voiceNavigator.speakPriority("Ride ended.")
            }
            VoiceAction.OpenTrips -> _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToTrips)
            VoiceAction.OpenCalls -> _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToCalls)
            VoiceAction.OpenSettings -> _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToSettings)
            is VoiceAction.Unrecognized -> {
                app.voiceNavigator.speakPriority("Try Navigate home, Play music, or Trigger SOS.")
            }
        }
    }

    private suspend fun navigateByVoiceQuery(query: String) {
        val transcript = _voiceCommandState.value.lastTranscript
        withContext(Dispatchers.IO) {
            val offlineMatch = app.offlineRegionRepository.searchOfflinePlaces(query).firstOrNull()
            if (Places.isInitialized()) {
                val found = runCatching {
                    val client = Places.createClient(app)
                    val req = FindAutocompletePredictionsRequest.builder()
                        .setQuery(query)
                        .build()
                    val res = client.findAutocompletePredictions(req).await()
                    res.autocompletePredictions.firstOrNull()
                }.getOrNull()
                if (found != null) {
                    val name = found.getPrimaryText(null).toString()
                    selectPredictionAndNavigate(
                        PlacePredictionItem(
                            placeId = found.placeId,
                            primaryText = name,
                            secondaryText = found.getSecondaryText(null).toString()
                        )
                    )
                    voiceService?.reportConfirmation(
                        category = VoiceCommandCategory.NAVIGATION,
                        label = "NAVIGATING • $name",
                        transcript = transcript
                    )
                    _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMaps)
                    return@withContext
                }
            }

            if (offlineMatch != null) {
                startRouteTo(offlineMatch)
                voiceService?.reportConfirmation(
                    category = VoiceCommandCategory.NAVIGATION,
                    label = "OFFLINE ROUTE • ${offlineMatch.name}",
                    transcript = transcript
                )
                _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMaps)
                return@withContext
            }

            val geocoded = geocodeSearch(query).firstOrNull()
            if (geocoded?.savedPlace != null) {
                startRouteTo(geocoded.savedPlace)
                voiceService?.reportConfirmation(
                    category = VoiceCommandCategory.NAVIGATION,
                    label = "NAVIGATING • ${geocoded.savedPlace.name}",
                    transcript = transcript
                )
                _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMaps)
            } else {
                voiceService?.reportConfirmation(
                    category = VoiceCommandCategory.ERROR,
                    label = "PLACE NOT FOUND: $query",
                    transcript = transcript,
                    isError = true
                )
                app.voiceNavigator.speakPriority("Could not find $query.")
                _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMaps)
            }
        }
    }

    // Ride & SOS actions
    fun startRide() = RideService.sendAction(app, RideService.ACTION_START_RIDE)
    fun stopRide() = RideService.sendAction(app, RideService.ACTION_STOP_RIDE)
    fun undoActiveAutoRide() = RideService.sendAction(app, RideService.ACTION_UNDO_RIDE)
    fun dismissCompletedTripBanner() = app.rideRepository.dismissCompletedTripBanner()
    fun triggerManualSos() = RideService.sendAction(app, RideService.ACTION_MANUAL_SOS)
    fun sendSosNow() = RideService.sendAction(app, RideService.ACTION_SEND_SOS_NOW)
    fun simulateCrashTest() = RideService.sendAction(app, RideService.ACTION_SIMULATE_CRASH)
    fun cancelCrashAlert(byVoice: Boolean = false) =
        RideService.sendAction(app, RideService.ACTION_CANCEL_CRASH, byVoice = byVoice)

    // Settings actions
    fun setSpeedUnit(unit: SpeedUnit) = viewModelScope.launch { app.preferencesRepository.setSpeedUnit(unit) }
    fun setKeepScreenOn(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setKeepScreenOn(enabled) }
    fun setBrightnessMode(mode: BrightnessMode) = viewModelScope.launch { app.preferencesRepository.setBrightnessMode(mode) }
    fun setAvoidTollsAndHighways(avoid: Boolean) = viewModelScope.launch { app.preferencesRepository.setAvoidTollsAndHighways(avoid) }
    fun setReadMessagesEnabled(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setReadMessagesEnabled(enabled) }
    fun setPrivacySenderOnly(senderOnly: Boolean) = viewModelScope.launch { app.preferencesRepository.setPrivacySenderOnly(senderOnly) }
    fun setAutoReplyMissedCalls(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setAutoReplyMissedCalls(enabled) }
    fun setCrashDetectionEnabled(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setCrashDetectionEnabled(enabled) }
    fun setCrashCountdownSeconds(seconds: Int) = viewModelScope.launch { app.preferencesRepository.setCrashCountdownSeconds(seconds) }
    fun setCrashTestMode(enabled: Boolean) = viewModelScope.launch { app.preferencesRepository.setCrashTestMode(enabled) }
    fun setCrashSensitivity(s: CrashSensitivity) = viewModelScope.launch { app.preferencesRepository.setCrashSensitivity(s) }
    fun updateOdometer(odomKm: Double, intervalKm: Double, resetLastService: Boolean) = viewModelScope.launch {
        app.preferencesRepository.updateOdometerAndService(odomKm, intervalKm, resetLastService)
    }

    fun setAutoStartEnabled(enabled: Boolean) {
        viewModelScope.launch {
            app.preferencesRepository.setAutoStartEnabled(enabled)
            if (enabled) {
                app.autoRideManager.register()
            } else {
                app.autoRideManager.unregister()
            }
        }
    }

    fun setAutoStartSpeedKmh(speedKmh: Int) = viewModelScope.launch {
        app.preferencesRepository.setAutoStartSpeedKmh(speedKmh)
    }

    fun setAutoStopMinutes(minutes: Int) = viewModelScope.launch {
        app.preferencesRepository.setAutoStopMinutes(minutes)
    }

    fun setSpeedAlertKmh(speedKmh: Int) = viewModelScope.launch {
        app.preferencesRepository.setSpeedAlertKmh(speedKmh)
    }

    fun addEmergencyContact(contact: EmergencyContact) = viewModelScope.launch {
        app.preferencesRepository.addEmergencyContact(contact)
    }

    fun removeEmergencyContact(phone: String) = viewModelScope.launch {
        app.preferencesRepository.removeEmergencyContact(phone)
    }

    // Offline Region & Map Tile downloads
    fun downloadOfflineRegion(name: String, lat: Double, lng: Double, radiusKm: Int = 25) {
        offlineDownloadJob?.cancel()
        offlineDownloadJob = viewModelScope.launch {
            val result = app.offlineRegionRepository.downloadRegion(name, lat, lng, radiusKm)
            if (result.isSuccess) {
                _offlineTileLayerEnabled.value = true
            }
        }
    }

    fun downloadMapAreaOffline(
        centerLat: Double,
        centerLng: Double,
        radiusKm: Int = 25,
        customName: String? = null
    ) {
        val label = customName?.trim()?.takeIf { it.isNotEmpty() }
            ?: String.format(Locale.US, "Map Area (%.2f, %.2f) %dkm", centerLat, centerLng, radiusKm)
        downloadOfflineRegion(label, centerLat, centerLng, radiusKm)
    }

    fun downloadCurrentAreaOffline(radiusKm: Int = 25) {
        val ride = rideState.value
        val lat = if (ride.hasLocationFix) ride.latitude else 37.7749
        val lng = if (ride.hasLocationFix) ride.longitude else -122.4194
        val label = if (ride.hasLocationFix) {
            String.format(Locale.US, "Current Area (%.2f, %.2f)", lat, lng)
        } else {
            "Default Ride Area (SF)"
        }
        downloadOfflineRegion(label, lat, lng, radiusKm = radiusKm)
    }

    fun cancelOfflineDownload() {
        offlineDownloadJob?.cancel()
        offlineDownloadJob = null
        app.offlineRegionRepository.cancelDownload()
    }

    fun clearOfflineDownloadError() {
        app.offlineRegionRepository.clearDownloadError()
    }

    fun toggleOfflineTileLayer() {
        _offlineTileLayerEnabled.value = !_offlineTileLayerEnabled.value
    }

    fun setOfflineTileLayerEnabled(enabled: Boolean) {
        _offlineTileLayerEnabled.value = enabled
    }

    fun deleteOfflineRegion(regionId: String) {
        app.offlineRegionRepository.deleteRegion(regionId)
        if (app.offlineRegionRepository.regions.value.isEmpty()) {
            _offlineTileLayerEnabled.value = false
        }
    }

    fun clearAllOfflineRegions() {
        app.offlineRegionRepository.clearAllRegions()
        _offlineTileLayerEnabled.value = false
    }

    // Maps & Places actions (Places SDK + Offline Cache + Geocoder fallback)
    fun searchPlaces(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _placePredictions.value = emptyList()
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val offlineItems = app.offlineRegionRepository.searchOfflinePlaces(trimmed).map { place ->
                PlacePredictionItem(
                    placeId = "offline_${place.name}_${place.lat}_${place.lng}",
                    primaryText = place.name,
                    secondaryText = place.address,
                    savedPlace = place
                )
            }

            val remoteItems = if (Places.isInitialized()) {
                runCatching {
                    val client = Places.createClient(app)
                    val req = FindAutocompletePredictionsRequest.builder()
                        .setQuery(trimmed)
                        .build()
                    val res = client.findAutocompletePredictions(req).await()
                    res.autocompletePredictions.take(5).map { pred ->
                        PlacePredictionItem(
                            placeId = pred.placeId,
                            primaryText = pred.getPrimaryText(null).toString(),
                            secondaryText = pred.getSecondaryText(null).toString()
                        )
                    }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }

            val fallbackItems = if (remoteItems.isEmpty()) geocodeSearch(trimmed) else emptyList()
            _placePredictions.value = (offlineItems + remoteItems + fallbackItems)
                .distinctBy { it.primaryText + "|" + it.secondaryText }
                .take(8)
        }
    }

    @Suppress("DEPRECATION")
    private fun geocodeSearch(query: String): List<PlacePredictionItem> {
        if (!Geocoder.isPresent()) return emptyList()
        return runCatching {
            val geocoder = Geocoder(app, Locale.getDefault())
            geocoder.getFromLocationName(query, 5).orEmpty().mapIndexed { idx, addr ->
                val title = addr.featureName ?: addr.locality ?: query
                val sub = addr.getAddressLine(0)
                    ?: listOfNotNull(addr.locality, addr.adminArea, addr.countryName).joinToString(", ")
                val place = SavedPlace(
                    name = title,
                    address = sub.ifBlank { query },
                    lat = addr.latitude,
                    lng = addr.longitude
                )
                PlacePredictionItem(
                    placeId = "geo_${idx}_${addr.latitude}_${addr.longitude}",
                    primaryText = place.name,
                    secondaryText = place.address,
                    savedPlace = place
                )
            }
        }.getOrDefault(emptyList())
    }

    fun selectPredictionAndNavigate(item: PlacePredictionItem) {
        if (item.savedPlace != null) {
            _selectedDestination.value = item.savedPlace
            _placePredictions.value = emptyList()
            startRouteTo(item.savedPlace)
            return
        }
        if (!Places.isInitialized()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val client = Places.createClient(app)
                val fields = listOf(Place.Field.DISPLAY_NAME, Place.Field.FORMATTED_ADDRESS, Place.Field.LOCATION)
                val req = FetchPlaceRequest.builder(item.placeId, fields).build()
                val res = client.fetchPlace(req).await()
                val loc = res.place.location ?: return@runCatching
                val saved = SavedPlace(
                    name = res.place.displayName ?: item.primaryText,
                    address = res.place.formattedAddress ?: item.secondaryText,
                    lat = loc.latitude,
                    lng = loc.longitude
                )
                _selectedDestination.value = saved
                _placePredictions.value = emptyList()
                startRouteTo(saved)
            }
        }
    }

    fun startRouteTo(place: SavedPlace, fallbackOrigin: LatLng? = null) {
        _selectedDestination.value = place
        val resolvedFallback = fallbackOrigin
            ?: offlineRegions.value.firstOrNull()?.let { LatLng(it.centerLat, it.centerLng) }
        app.navigationEngine.startNavigation(place.name, LatLng(place.lat, place.lng), resolvedFallback)
    }

    fun startRouteToCoordinates(label: String, latLng: LatLng, fallbackOrigin: LatLng? = null) {
        val place = SavedPlace(
            name = label,
            address = String.format(Locale.US, "%.5f, %.5f", latLng.latitude, latLng.longitude),
            lat = latLng.latitude,
            lng = latLng.longitude
        )
        _selectedDestination.value = place
        val resolvedFallback = fallbackOrigin
            ?: offlineRegions.value.firstOrNull()?.let { LatLng(it.centerLat, it.centerLng) }
        app.navigationEngine.startNavigation(label, latLng, resolvedFallback)
    }

    fun saveSelectedAsHome() {
        val place = _selectedDestination.value ?: return
        viewModelScope.launch { app.preferencesRepository.setHomePlace(place) }
    }

    fun saveSelectedAsWork() {
        val place = _selectedDestination.value ?: return
        viewModelScope.launch { app.preferencesRepository.setWorkPlace(place) }
    }

    fun stopNavigation() = app.navigationEngine.stopNavigation()

    // Local & External Music actions
    fun refreshMusicLibrary() {
        viewModelScope.launch {
            _musicLibrary.value = app.localMusicRepository.loadLibrary()
        }
    }

    fun playTracks(tracks: List<AudioTrack>, startIndex: Int = 0) = app.musicControllerHolder.playTracks(tracks, startIndex)
    fun togglePlayPause() = app.musicControllerHolder.togglePlayPause()
    fun skipNext() = app.musicControllerHolder.skipNext()
    fun skipPrevious() = app.musicControllerHolder.skipPrevious()
    fun seekTo(positionMs: Long) = app.musicControllerHolder.seekTo(positionMs)
    fun adjustVolume(deltaPercent: Int) = app.musicControllerHolder.adjustAppVolume(deltaPercent)

    fun selectExternalMusicSession(packageName: String) = app.mediaControllerHub.selectSession(packageName)
    fun externalPlayPause() = app.mediaControllerHub.playPause()
    fun externalSkipNext() = app.mediaControllerHub.skipNext()
    fun externalSkipPrevious() = app.mediaControllerHub.skipPrevious()
    fun externalSeekTo(positionMs: Long) = app.mediaControllerHub.seekTo(positionMs)
    fun adjustMediaStreamVolume(stepDelta: Int) = app.mediaControllerHub.adjustMusicVolume(stepDelta)
    fun openNotificationAccessForMedia(context: Context) = app.mediaControllerHub.openNotificationAccessSettings(context)
    fun openOrInstallMusicApp(context: Context, packageName: String) = app.mediaControllerHub.openOrInstallApp(context, packageName)

    fun dashboardPlayPause() {
        val local = musicPlayback.value
        when {
            local.isPlaying || (externalNowPlaying.value == null && local.queueCount > 0) -> {
                togglePlayPause()
            }
            externalNowPlaying.value != null -> {
                externalPlayPause()
            }
            else -> {
                viewModelScope.launch {
                    val lib = _musicLibrary.value.takeIf { it.songs.isNotEmpty() }
                        ?: app.localMusicRepository.loadLibrary().also { _musicLibrary.value = it }
                    if (lib.songs.isNotEmpty()) {
                        playTracks(lib.songs, 0)
                    } else {
                        _voiceNavEvents.tryEmit(VoiceNavigationTarget.ToMusic)
                    }
                }
            }
        }
    }

    fun dashboardSkipNext() {
        if (musicPlayback.value.isPlaying || (externalNowPlaying.value == null && musicPlayback.value.queueCount > 0)) {
            skipNext()
        } else if (externalNowPlaying.value != null) {
            externalSkipNext()
        } else {
            skipNext()
        }
    }

    fun dashboardSkipPrevious() {
        if (musicPlayback.value.isPlaying || (externalNowPlaying.value == null && musicPlayback.value.queueCount > 0)) {
            skipPrevious()
        } else if (externalNowPlaying.value != null) {
            externalSkipPrevious()
        } else {
            skipPrevious()
        }
    }

    /**
     * Forwards hardware helmet communication media key presses intercepted while RideMode
     * is in the foreground directly into [RideMediaService]'s `MediaSessionCompat` pipeline.
     */
    fun handleHardwareMediaKey(event: KeyEvent): Boolean {
        if (!HelmetMediaSessionBridge.isHardwareMediaKeyCode(event.keyCode)) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val intent = Intent(app, RideMediaService::class.java).apply {
                action = Intent.ACTION_MEDIA_BUTTON
                putExtra(Intent.EXTRA_KEY_EVENT, event)
            }
            runCatching { app.startService(intent) }
        }
        return true
    }

    // Calls actions
    fun answerIncomingCall() = app.rideCallManager.answerIncomingCall()
    fun declineIncomingCall() = app.rideCallManager.declineIncomingCall()

    // Trips actions
    fun observeTrip(tripId: Long): Flow<TripEntity?> = app.tripRepository.observeTrip(tripId)
    fun observeTripPoints(tripId: Long): Flow<List<TripPointEntity>> = app.tripRepository.observeTripPoints(tripId)
    fun deleteTrip(tripId: Long) = viewModelScope.launch { app.tripRepository.deleteTrip(tripId) }

    suspend fun deleteTripWithBackup(tripId: Long): Boolean {
        val pair = app.tripRepository.getTripWithPoints(tripId) ?: return false
        lastDeletedTripBackup = pair
        app.tripRepository.deleteTrip(tripId)
        return true
    }

    fun undoLastDeletedTrip() {
        val backup = lastDeletedTripBackup ?: return
        lastDeletedTripBackup = null
        viewModelScope.launch {
            app.tripRepository.restoreDeletedTrip(backup.first, backup.second)
        }
    }

    suspend fun exportTripGpxToUri(tripId: Long, uri: android.net.Uri): Boolean = withContext(Dispatchers.IO) {
        val pair = app.tripRepository.getTripWithPoints(tripId) ?: return@withContext false
        runCatching {
            app.contentResolver.openOutputStream(uri)?.use { out ->
                GpxExporter.writeGpx(pair.first, pair.second, out)
            } ?: return@withContext false
            true
        }.getOrDefault(false)
    }

    suspend fun createShareGpxChooserIntent(tripId: Long): Intent? = withContext(Dispatchers.IO) {
        val pair = app.tripRepository.getTripWithPoints(tripId) ?: return@withContext null
        val uri = GpxExporter.writeGpxToShareCache(app, pair.first, pair.second) ?: return@withContext null
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/gpx+xml"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "RideMode Track: ${GpxExporter.suggestedFileName(pair.first)}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Intent.createChooser(sendIntent, "Share GPX Track").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun exportAllTripsZipToUri(uri: android.net.Uri): Boolean = withContext(Dispatchers.IO) {
        val all = app.tripRepository.getAllTripsWithPoints()
        if (all.isEmpty()) return@withContext false
        runCatching {
            app.contentResolver.openOutputStream(uri)?.use { out ->
                GpxExporter.writeAllTripsZip(all, out)
            } ?: return@withContext false
            true
        }.getOrDefault(false)
    }
}
