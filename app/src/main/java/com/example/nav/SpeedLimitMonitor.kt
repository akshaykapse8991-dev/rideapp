package com.example.nav

import com.example.BuildConfig
import com.example.data.RidePreferencesRepository
import com.example.data.SpeedUnit
import com.example.data.TripRepository
import com.example.ride.RideRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Monitors the rider's live GPS breadcrumbs and queries Google Maps Speed Limits API
 * to keep [RideRepository] updated with the current road's posted speed limit.
 */
class SpeedLimitMonitor(
    private val rideRepository: RideRepository,
    private val prefsRepository: RidePreferencesRepository,
    private val roadsApi: RoadsApiService,
    private val apiKeyProvider: () -> String = { BuildConfig.MAPS_API_KEY }
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val recentBreadcrumbs = ArrayDeque<Pair<Double, Double>>()
    private var lastQueryLat: Double = 0.0
    private var lastQueryLng: Double = 0.0
    private var lastQueryTimeMs: Long = 0L
    private var lastQueryUnit: SpeedUnit? = null
    private var currentUnit: SpeedUnit = SpeedUnit.KMH
    private var inFlight: Boolean = false

    init {
        scope.launch {
            prefsRepository.settingsFlow
                .map { it.speedUnit }
                .distinctUntilChanged()
                .collect { unit ->
                    val changed = currentUnit != unit
                    currentUnit = unit
                    if (changed) {
                        val state = rideRepository.rideState.value
                        if (state.hasLocationFix) {
                            maybeRefreshSpeedLimit(
                                lat = state.latitude,
                                lng = state.longitude,
                                speedMps = state.speedMps,
                                forceUnitRefresh = true
                            )
                        }
                    }
                }
        }

        scope.launch {
            rideRepository.rideState.collect { ride ->
                if (ride.hasLocationFix) {
                    recordBreadcrumb(ride.latitude, ride.longitude)
                    maybeRefreshSpeedLimit(
                        lat = ride.latitude,
                        lng = ride.longitude,
                        speedMps = ride.speedMps,
                        forceUnitRefresh = false
                    )
                }
            }
        }
    }

    private fun recordBreadcrumb(lat: Double, lng: Double) {
        val last = recentBreadcrumbs.lastOrNull()
        if (last == null || TripRepository.haversineMeters(last.first, last.second, lat, lng) >= 8.0) {
            recentBreadcrumbs.addLast(lat to lng)
            while (recentBreadcrumbs.size > MAX_BREADCRUMBS) {
                recentBreadcrumbs.removeFirst()
            }
        }
    }

    private suspend fun maybeRefreshSpeedLimit(
        lat: Double,
        lng: Double,
        speedMps: Float,
        forceUnitRefresh: Boolean
    ) {
        if (inFlight) return
        val apiKey = apiKeyProvider()
        if (!MapSdkAvailability.isValidApiKey(apiKey)) return

        val now = System.currentTimeMillis()
        val hasPrevious = lastQueryTimeMs > 0L
        val distSinceLastM = if (hasPrevious) {
            TripRepository.haversineMeters(lastQueryLat, lastQueryLng, lat, lng)
        } else Double.MAX_VALUE
        val elapsedMs = now - lastQueryTimeMs

        val shouldFetch = when {
            forceUnitRefresh && elapsedMs >= MIN_COOLDOWN_MS -> true
            !hasPrevious -> true
            lastQueryUnit != currentUnit && elapsedMs >= MIN_COOLDOWN_MS -> true
            distSinceLastM >= MIN_DISTANCE_METERS && elapsedMs >= MIN_COOLDOWN_MS -> true
            speedMps >= 1.5f && elapsedMs >= MAX_STALE_MOVING_MS -> true
            else -> false
        }
        if (!shouldFetch) return

        inFlight = true
        lastQueryLat = lat
        lastQueryLng = lng
        lastQueryTimeMs = now
        val requestedUnit = currentUnit
        lastQueryUnit = requestedUnit

        try {
            val pathParam = buildPathParam(recentBreadcrumbs.toList().ifEmpty { listOf(lat to lng) })
            val unitsParam = if (requestedUnit == SpeedUnit.MPH) "MPH" else "KPH"
            val response = roadsApi.getSpeedLimits(
                path = pathParam,
                units = unitsParam,
                apiKey = apiKey
            )
            val parsed = parseSpeedLimit(response)
            if (parsed != null) {
                rideRepository.updateState { current ->
                    current.copy(
                        roadSpeedLimitValue = parsed.value,
                        roadSpeedLimitUnit = parsed.unit,
                        roadSpeedLimitKmh = parsed.kmh,
                        roadSpeedLimitPlaceId = parsed.placeId
                    )
                }
            }
        } catch (_: Exception) {
            // Keep last known road speed limit until rider moves further or limit expires
        } finally {
            inFlight = false
        }
    }

    data class ParsedRoadLimit(
        val value: Int,
        val unit: SpeedUnit,
        val kmh: Float,
        val placeId: String?
    )

    companion object {
        private const val MAX_BREADCRUMBS = 4
        private const val MIN_COOLDOWN_MS = 10_000L
        private const val MAX_STALE_MOVING_MS = 20_000L
        private const val MIN_DISTANCE_METERS = 150.0

        fun buildPathParam(points: List<Pair<Double, Double>>): String {
            return points.joinToString("|") { (lat, lng) ->
                String.format(Locale.US, "%.6f,%.6f", lat, lng)
            }
        }

        fun parseSpeedLimit(response: SpeedLimitsResponse): ParsedRoadLimit? {
            val entry = response.speedLimits?.lastOrNull { (it.speedLimit ?: 0.0) > 0.0 } ?: return null
            val raw = entry.speedLimit ?: return null
            val unit = if (entry.units.equals("MPH", ignoreCase = true)) SpeedUnit.MPH else SpeedUnit.KMH
            val rounded = raw.roundToInt().coerceAtLeast(1)
            val kmh = if (unit == SpeedUnit.MPH) rounded * 1.609344f else rounded.toFloat()
            return ParsedRoadLimit(
                value = rounded,
                unit = unit,
                kmh = kmh,
                placeId = entry.placeId
            )
        }
    }
}
