package com.example

import android.app.Application
import com.example.comms.CommsCoordinator
import com.example.comms.RideCallManager
import com.example.data.NetworkStatusMonitor
import com.example.data.OfflineRegionRepository
import com.example.data.RidePreferencesRepository
import com.example.data.TripRepository
import com.example.data.db.AppDatabase
import com.example.music.LocalMusicRepository
import com.example.music.MediaControllerHub
import com.example.music.MusicControllerHolder
import com.example.nav.NavigationEngine
import com.example.nav.RoadsApiService
import com.example.nav.RoutesApiService
import com.example.nav.SpeedLimitMonitor
import com.example.nav.VoiceNavigator
import com.example.ride.AutoRideManager
import com.example.ride.RideRepository
import com.google.android.libraries.places.api.Places
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class RideModeApp : Application() {

    internal val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: AppDatabase
        private set
    lateinit var preferencesRepository: RidePreferencesRepository
        private set
    lateinit var tripRepository: TripRepository
        private set
    lateinit var rideRepository: RideRepository
        private set
    lateinit var autoRideManager: AutoRideManager
        private set
    lateinit var offlineRegionRepository: OfflineRegionRepository
        private set
    lateinit var networkStatusMonitor: NetworkStatusMonitor
        private set
    lateinit var voiceNavigator: VoiceNavigator
        private set
    lateinit var routesApiService: RoutesApiService
        private set
    lateinit var roadsApiService: RoadsApiService
        private set
    lateinit var speedLimitMonitor: SpeedLimitMonitor
        private set
    lateinit var navigationEngine: NavigationEngine
        private set
    lateinit var localMusicRepository: LocalMusicRepository
        private set
    lateinit var musicControllerHolder: MusicControllerHolder
        private set
    lateinit var mediaControllerHub: MediaControllerHub
        private set
    lateinit var rideCallManager: RideCallManager
        private set
    lateinit var commsCoordinator: CommsCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getInstance(this)
        preferencesRepository = RidePreferencesRepository(this)
        tripRepository = TripRepository(
            tripDao = database.tripDao(),
            crashLogDao = database.crashLogDao(),
            prefsRepo = preferencesRepository
        )
        rideRepository = RideRepository()
        autoRideManager = AutoRideManager(this)
        offlineRegionRepository = OfflineRegionRepository(this)
        networkStatusMonitor = NetworkStatusMonitor(this)
        voiceNavigator = VoiceNavigator(this)
        routesApiService = RoutesApiService.create()
        roadsApiService = RoadsApiService.create()
        speedLimitMonitor = SpeedLimitMonitor(
            rideRepository = rideRepository,
            prefsRepository = preferencesRepository,
            roadsApi = roadsApiService
        )
        navigationEngine = NavigationEngine(
            rideRepository = rideRepository,
            prefsRepository = preferencesRepository,
            routesApi = routesApiService,
            voiceNavigator = voiceNavigator,
            offlineRegionRepository = offlineRegionRepository,
            networkStatusMonitor = networkStatusMonitor
        )
        localMusicRepository = LocalMusicRepository(this)
        musicControllerHolder = MusicControllerHolder(this)
        mediaControllerHub = MediaControllerHub(this)
        rideCallManager = RideCallManager(
            context = this,
            rideRepository = rideRepository,
            prefsRepository = preferencesRepository,
            voiceNavigator = voiceNavigator
        )
        rideCallManager.registerIfPermitted()
        commsCoordinator = CommsCoordinator(
            context = this,
            prefsRepository = preferencesRepository,
            voiceNavigator = voiceNavigator,
            callManager = rideCallManager
        )

        val apiKey = BuildConfig.MAPS_API_KEY
        if (com.example.nav.MapSdkAvailability.isValidApiKey(apiKey) && !Places.isInitialized()) {
            runCatching {
                Places.initializeWithNewPlacesApiEnabled(applicationContext, apiKey)
            }
        }

        appScope.launch {
            if (!rideRepository.rideState.value.isRiding) {
                tripRepository.recoverAndFinalizeOrphanTrips()
            }
            val settings = preferencesRepository.settingsFlow.first()
            if (settings.autoStartEnabled) {
                autoRideManager.register()
            }
        }
    }

    override fun onTerminate() {
        networkStatusMonitor.release()
        musicControllerHolder.release()
        mediaControllerHub.release()
        voiceNavigator.shutdown()
        super.onTerminate()
    }
}
