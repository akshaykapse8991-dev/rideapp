package com.example.nav

import com.example.BuildConfig
import com.example.data.NetworkStatusMonitor
import com.example.data.OfflineRegionRepository
import com.example.data.RidePreferencesRepository
import com.example.data.RideSettings
import com.example.data.SpeedUnit
import com.example.ride.RideRepository
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

data class NavStep(
    val instruction: String,
    val maneuver: String,
    val distanceMeters: Int,
    val endLatLng: LatLng
)

data class NavState(
    val isNavigating: Boolean = false,
    val isLoadingRoute: Boolean = false,
    val isRerouting: Boolean = false,
    val isOfflineGuidance: Boolean = false,
    val destinationName: String = "",
    val destinationLatLng: LatLng? = null,
    val nextInstruction: String = "Select a destination",
    val maneuverType: String = "STRAIGHT",
    val distanceToTurnMeters: Int = 0,
    val eta: String = "--",
    val remainingDistanceMeters: Int = 0,
    val polylinePoints: List<LatLng> = emptyList(),
    val errorMessage: String? = null
)

class NavigationEngine(
    private val rideRepository: RideRepository,
    private val prefsRepository: RidePreferencesRepository,
    private val routesApi: RoutesApiService,
    private val voiceNavigator: VoiceNavigator,
    private val offlineRegionRepository: OfflineRegionRepository,
    private val networkStatusMonitor: NetworkStatusMonitor? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _navState = MutableStateFlow(NavState())
    val navState: StateFlow<NavState> = _navState.asStateFlow()

    private var steps: List<NavStep> = emptyList()
    private var currentStepIndex: Int = 0
    private var totalDurationSec: Int = 0
    private var totalDistanceMeters: Int = 0

    // Announcement milestones per step index
    private var announced500m = false
    private var announced200m = false
    private var announcedAtTurn = false

    // Off-route tracking: >40 m for >=5 seconds
    private var offRouteSinceMs: Long = 0L
    private var lastRerouteRequestMs: Long = 0L

    // Speed alert cooldown
    private var cachedSettings: RideSettings = RideSettings()
    private var lastSpeedAlertAtMs: Long = 0L

    init {
        scope.launch {
            prefsRepository.settingsFlow.collect { s ->
                cachedSettings = s
            }
        }
        scope.launch {
            rideRepository.rideState.collect { ride ->
                if (ride.isRiding) {
                    checkSpeedAlert(ride)
                }
                val state = _navState.value
                if (state.isNavigating && ride.hasLocationFix) {
                    processLocationUpdate(LatLng(ride.latitude, ride.longitude))
                }
            }
        }
    }

    private fun checkSpeedAlert(ride: com.example.ride.RideState) {
        val thresholdKmh = ride.effectiveSpeedLimitKmh(cachedSettings)
        if (thresholdKmh <= 0f) return
        val now = System.currentTimeMillis()
        if (ride.hasLocationFix && ride.speedKmh > thresholdKmh && now - lastSpeedAlertAtMs >= SPEED_ALERT_COOLDOWN_MS) {
            lastSpeedAlertAtMs = now
            val limitDisplay = ride.effectiveSpeedLimitDisplay(cachedSettings)
            val msg = if (ride.hasRoadSpeedLimit()) {
                "Speed limit $limitDisplay. Slow down."
            } else if (cachedSettings.speedUnit == SpeedUnit.KMH) {
                "Speed alert. ${ride.speedKmh.toInt()} kilometers per hour."
            } else {
                val mph = (ride.speedKmh * 0.621371f).toInt()
                "Speed alert. $mph miles per hour."
            }
            voiceNavigator.speakPriority(msg)
        }
    }

    fun startNavigation(
        destinationName: String,
        destination: LatLng,
        fallbackOrigin: LatLng? = null
    ) {
        scope.launch {
            _navState.update {
                it.copy(
                    isLoadingRoute = true,
                    destinationName = destinationName,
                    destinationLatLng = destination,
                    errorMessage = null
                )
            }
            val ride = rideRepository.rideState.value
            val origin = when {
                ride.hasLocationFix -> LatLng(ride.latitude, ride.longitude)
                fallbackOrigin != null -> fallbackOrigin
                else -> {
                    _navState.update {
                        it.copy(
                            isLoadingRoute = false,
                            errorMessage = "Waiting for GPS fix to compute route."
                        )
                    }
                    return@launch
                }
            }
            fetchAndActivateRoute(origin, destination, destinationName, isReroute = false)
        }
    }

    fun stopNavigation() {
        steps = emptyList()
        currentStepIndex = 0
        offRouteSinceMs = 0L
        _navState.value = NavState()
    }

    private fun activateOfflineFallback(
        origin: LatLng,
        destination: LatLng,
        destinationName: String
    ) {
        steps = emptyList()
        currentStepIndex = 0
        offRouteSinceMs = 0L
        val fallback = offlineRegionRepository.buildOfflineNavFallback(origin, destination, destinationName)
            .copy(isOfflineGuidance = true)
        _navState.value = fallback
        val covered = offlineRegionRepository.hasOfflineCoverageNear(destination.latitude, destination.longitude)
        val regionNote = if (covered) "Offline region active." else "Offline compass mode."
        voiceNavigator.speakPriority("$regionNote Head toward $destinationName.")
    }

    private suspend fun fetchAndActivateRoute(
        origin: LatLng,
        destination: LatLng,
        destinationName: String,
        isReroute: Boolean
    ) {
        val apiKey = BuildConfig.MAPS_API_KEY
        val isOffline = networkStatusMonitor?.refresh() == true
        if (isOffline || !MapSdkAvailability.isValidApiKey(apiKey)) {
            activateOfflineFallback(origin, destination, destinationName)
            return
        }

        val settings = prefsRepository.settingsFlow.first()
        val modifiers = RouteModifiers(
            avoidTolls = settings.avoidTollsAndHighways,
            avoidHighways = settings.avoidTollsAndHighways
        )
        val request = ComputeRoutesRequest(
            origin = RouteWaypoint(RouteLocationWrapper(RouteLatLng(origin.latitude, origin.longitude))),
            destination = RouteWaypoint(RouteLocationWrapper(RouteLatLng(destination.latitude, destination.longitude))),
            travelMode = "TWO_WHEELER",
            routeModifiers = modifiers
        )

        val response = runCatching {
            routesApi.computeRoutes(apiKey = apiKey, request = request)
        }.getOrElse {
            // Fallback to DRIVE if TWO_WHEELER is unsupported in the rider's region
            runCatching {
                routesApi.computeRoutes(
                    apiKey = apiKey,
                    request = request.copy(travelMode = "DRIVE")
                )
            }.getOrElse {
                // Fallback to offline downloaded region / compass guidance when offline or unreachable
                activateOfflineFallback(origin, destination, destinationName)
                return
            }
        }

        val route = response.routes?.firstOrNull()
        val encoded = route?.polyline?.encodedPolyline
        if (route == null || encoded.isNullOrBlank()) {
            activateOfflineFallback(origin, destination, destinationName)
            return
        }

        val decodedPoints = PolylineDecoder.decode(encoded)
        val parsedSteps = route.legs?.flatMap { leg ->
            leg.steps.orEmpty().mapNotNull { dto ->
                val end = dto.endLocation?.latLng ?: return@mapNotNull null
                val instruction = dto.navigationInstruction?.instructions
                    ?.takeIf { it.isNotBlank() } ?: "Continue straight"
                val maneuver = dto.navigationInstruction?.maneuver ?: "STRAIGHT"
                NavStep(
                    instruction = instruction,
                    maneuver = maneuver,
                    distanceMeters = dto.distanceMeters ?: 0,
                    endLatLng = LatLng(end.latitude, end.longitude)
                )
            }
        }.orEmpty()

        totalDurationSec = parseDurationSeconds(route.duration)
        totalDistanceMeters = route.distanceMeters ?: 0
        steps = parsedSteps
        currentStepIndex = 0
        resetStepAnnouncements()
        offRouteSinceMs = 0L

        val firstStep = steps.firstOrNull()
        _navState.value = NavState(
            isNavigating = true,
            isLoadingRoute = false,
            isRerouting = false,
            isOfflineGuidance = false,
            destinationName = destinationName,
            destinationLatLng = destination,
            nextInstruction = firstStep?.instruction ?: "Proceed to $destinationName",
            maneuverType = firstStep?.maneuver ?: "STRAIGHT",
            distanceToTurnMeters = firstStep?.distanceMeters ?: totalDistanceMeters,
            eta = formatEta(totalDurationSec),
            remainingDistanceMeters = totalDistanceMeters,
            polylinePoints = decodedPoints
        )

        if (isReroute) {
            voiceNavigator.speakPriority("Rerouting. ${firstStep?.instruction ?: ""}")
        } else {
            voiceNavigator.speakPriority(
                "Starting route to $destinationName. ${firstStep?.instruction ?: ""}"
            )
        }
    }

    private fun processLocationUpdate(currentPos: LatLng) {
        val state = _navState.value
        val now = System.currentTimeMillis()

        // Offline compass fallback guidance updates
        if (steps.isEmpty()) {
            val dest = state.destinationLatLng ?: return
            val updated = offlineRegionRepository.buildOfflineNavFallback(currentPos, dest, state.destinationName)
                .copy(isOfflineGuidance = true)
            if (updated.remainingDistanceMeters <= 40) {
                voiceNavigator.speakPriority("You have arrived at ${state.destinationName}.")
                stopNavigation()
            } else {
                _navState.value = updated
            }
            return
        }

        // 1. Off-route check (>40 meters for >=5 seconds)
        val distFromRoute = PolylineDecoder.distanceToPolylineMeters(currentPos, state.polylinePoints)
        if (distFromRoute > 40.0) {
            if (offRouteSinceMs == 0L) {
                offRouteSinceMs = now
            } else if (now - offRouteSinceMs >= 5_000L && now - lastRerouteRequestMs >= 10_000L) {
                lastRerouteRequestMs = now
                offRouteSinceMs = 0L
                val dest = state.destinationLatLng ?: return
                _navState.update { it.copy(isRerouting = true) }
                scope.launch {
                    fetchAndActivateRoute(currentPos, dest, state.destinationName, isReroute = true)
                }
                return
            }
        } else {
            offRouteSinceMs = 0L
        }

        // 2. Step progression & voice alerts at 500 m, 200 m, and at the turn
        val activeStep = steps.getOrNull(currentStepIndex) ?: return
        val distToTurn = PolylineDecoder.distanceMeters(currentPos, activeStep.endLatLng).toInt()

        if (distToTurn <= 25 && currentStepIndex < steps.lastIndex) {
            currentStepIndex++
            resetStepAnnouncements()
            val next = steps[currentStepIndex]
            voiceNavigator.speak(next.instruction)
        } else if (distToTurn <= 35 && !announcedAtTurn) {
            announcedAtTurn = true
            voiceNavigator.speak(activeStep.instruction)
        } else if (distToTurn in 150..220 && !announced200m) {
            announced200m = true
            voiceNavigator.speak("In 200 meters, ${activeStep.instruction}")
        } else if (distToTurn in 440..530 && !announced500m) {
            announced500m = true
            voiceNavigator.speak("In 500 meters, ${activeStep.instruction}")
        }

        // Remaining distance & ETA estimation
        val remainingMeters = distToTurn + steps.drop(currentStepIndex + 1).sumOf { it.distanceMeters }
        val fraction = if (totalDistanceMeters > 0) {
            (remainingMeters.toFloat() / totalDistanceMeters.toFloat()).coerceIn(0f, 1f)
        } else 0f
        val estRemainingSec = (totalDurationSec * fraction).toInt()

        val updatedStep = steps.getOrNull(currentStepIndex) ?: activeStep
        val finalDistToTurn = PolylineDecoder.distanceMeters(currentPos, updatedStep.endLatLng).toInt()

        if (currentStepIndex == steps.lastIndex && finalDistToTurn <= 30) {
            voiceNavigator.speakPriority("You have arrived at ${state.destinationName}.")
            stopNavigation()
            return
        }

        _navState.update {
            it.copy(
                nextInstruction = updatedStep.instruction,
                maneuverType = updatedStep.maneuver,
                distanceToTurnMeters = finalDistToTurn,
                remainingDistanceMeters = remainingMeters,
                eta = formatEta(estRemainingSec)
            )
        }
    }

    private fun resetStepAnnouncements() {
        announced500m = false
        announced200m = false
        announcedAtTurn = false
    }

    private fun parseDurationSeconds(raw: String?): Int {
        if (raw.isNullOrBlank()) return 0
        return raw.removeSuffix("s").toDoubleOrNull()?.toInt() ?: 0
    }

    private fun formatEta(seconds: Int): String {
        val mins = (seconds / 60).coerceAtLeast(1)
        val hours = mins / 60
        val remMins = mins % 60
        return if (hours > 0) String.format(Locale.US, "%dh %02dm", hours, remMins)
        else "$mins min"
    }

    companion object {
        private const val SPEED_ALERT_COOLDOWN_MS = 30_000L
    }
}
