package com.example.ride

import com.example.data.RideSettings
import com.example.data.SpeedUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.roundToInt

enum class RidePhase {
    IDLE,
    PENDING_AUTO,
    RIDING
}

data class RideState(
    val isRiding: Boolean = false,
    val ridePhase: RidePhase = RidePhase.IDLE,
    val startedAuto: Boolean = false,
    val activeTripId: Long? = null,
    val speedMps: Float = 0f,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val hasLocationFix: Boolean = false,
    val gpsAccuracyM: Float = 0f,
    val bearing: Float = 0f,
    val distanceKm: Double = 0.0,
    val elapsedSec: Long = 0L,
    val movingTimeSec: Long = 0L,
    val maxSpeedKmh: Float = 0f,
    val loggedPointCount: Int = 0,
    val lastCompletedTripId: Long? = null,
    val lastCompletedTripSummary: String? = null,
    val roadSpeedLimitValue: Int? = null,
    val roadSpeedLimitUnit: SpeedUnit? = null,
    val roadSpeedLimitKmh: Float? = null,
    val roadSpeedLimitPlaceId: String? = null,
    val isCrashAlertActive: Boolean = false,
    val crashCountdownSec: Int = 30,
    val crashTotalCountdownSec: Int = 30,
    val isCrashDetectionActive: Boolean = false,
    val crashPeakG: Float = 0f,
    val crashSpeedDropKmh: Float = 0f,
    val crashIsTestMode: Boolean = false,
    val sosDispatchedBanner: String? = null
) {
    val speedKmh: Float get() = speedMps * 3.6f
    val speedMph: Float get() = speedMps * 2.2369363f

    fun hasRoadSpeedLimit(): Boolean = roadSpeedLimitKmh != null && roadSpeedLimitKmh > 0f

    fun effectiveSpeedLimitKmh(settings: RideSettings): Float {
        return roadSpeedLimitKmh?.takeIf { it > 0f } ?: settings.speedAlertKmh.toFloat()
    }

    fun effectiveSpeedLimitDisplay(settings: RideSettings): Int {
        val roadVal = roadSpeedLimitValue
        val roadUnit = roadSpeedLimitUnit
        if (roadVal != null && roadVal > 0 && roadUnit != null) {
            return when {
                roadUnit == settings.speedUnit -> roadVal
                settings.speedUnit == SpeedUnit.MPH -> (roadVal * 0.621371f).roundToInt()
                else -> (roadVal * 1.609344f).roundToInt()
            }
        }
        return if (settings.speedUnit == SpeedUnit.KMH) settings.speedAlertKmh
        else (settings.speedAlertKmh * 0.621371f).roundToInt()
    }

    fun isExceedingSpeedLimit(settings: RideSettings): Boolean {
        val limitKmh = effectiveSpeedLimitKmh(settings)
        return hasLocationFix && limitKmh > 0f && speedKmh > limitKmh
    }
}

class RideRepository {
    private val _rideState = MutableStateFlow(RideState())
    val rideState: StateFlow<RideState> = _rideState.asStateFlow()

    fun updateState(transform: (RideState) -> RideState) {
        _rideState.update(transform)
    }

    fun resetRideMetrics(
        completedTripId: Long? = null,
        completedSummary: String? = null
    ) {
        _rideState.update { current ->
            current.copy(
                isRiding = false,
                ridePhase = RidePhase.IDLE,
                startedAuto = false,
                activeTripId = null,
                distanceKm = 0.0,
                elapsedSec = 0L,
                movingTimeSec = 0L,
                maxSpeedKmh = 0f,
                loggedPointCount = 0,
                lastCompletedTripId = completedTripId ?: current.lastCompletedTripId,
                lastCompletedTripSummary = completedSummary ?: current.lastCompletedTripSummary
            )
        }
    }

    fun dismissCompletedTripBanner() {
        _rideState.update { current ->
            current.copy(lastCompletedTripId = null, lastCompletedTripSummary = null)
        }
    }
}
