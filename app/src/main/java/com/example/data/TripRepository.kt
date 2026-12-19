package com.example.data

import com.example.data.db.CrashLogDao
import com.example.data.db.CrashLogEntity
import com.example.data.db.TripDao
import com.example.data.db.TripEntity
import com.example.data.db.TripPointEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class TripRepository(
    private val tripDao: TripDao,
    private val crashLogDao: CrashLogDao,
    private val prefsRepo: RidePreferencesRepository
) {
    val allTrips: Flow<List<TripEntity>> = tripDao.observeAllTrips()
    val recentCrashLogs: Flow<List<CrashLogEntity>> = crashLogDao.observeRecentLogs()

    fun observeTrip(tripId: Long): Flow<TripEntity?> = tripDao.observeTrip(tripId)
    fun observeTripPoints(tripId: Long): Flow<List<TripPointEntity>> = tripDao.observePointsForTrip(tripId)

    suspend fun startNewTrip(
        startTime: Long = System.currentTimeMillis(),
        startedAuto: Boolean = false
    ): Long = withContext(Dispatchers.IO) {
        tripDao.insertTrip(
            TripEntity(
                startTime = startTime,
                startedAuto = startedAuto,
                status = "ACTIVE",
                isFinished = false
            )
        )
    }

    suspend fun recoverUnfinishedTrip(): Pair<TripEntity, List<TripPointEntity>>? = withContext(Dispatchers.IO) {
        val active = tripDao.getActiveUnfinishedTrip() ?: return@withContext null
        val points = tripDao.getPointsForTrip(active.id)
        active to points
    }

    /**
     * Finalizes any stale ACTIVE trips left behind after a process kill when no RideService
     * is currently active, preserving recorded points instead of losing data.
     */
    suspend fun recoverAndFinalizeOrphanTrips() = withContext(Dispatchers.IO) {
        val active = tripDao.getActiveUnfinishedTrip() ?: return@withContext
        val points = tripDao.getPointsForTrip(active.id)
        val fallbackEnd = points.lastOrNull()?.timestamp ?: System.currentTimeMillis()
        finalizeTrip(active.id, endTime = fallbackEnd, deleteIfTooShort = true)
    }

    suspend fun appendPointsBatch(
        tripId: Long,
        points: List<TripPointEntity>,
        currentStats: TripEntity?
    ) = withContext(Dispatchers.IO) {
        if (points.isNotEmpty()) {
            tripDao.insertPoints(points)
        }
        if (currentStats != null) {
            tripDao.updateTrip(currentStats)
        }
    }

    suspend fun finalizeTrip(
        tripId: Long,
        endTime: Long = System.currentTimeMillis(),
        deleteIfTooShort: Boolean = false
    ): Pair<TripEntity, Int>? = withContext(Dispatchers.IO) {
        val trip = tripDao.getTripById(tripId) ?: return@withContext null
        val points = tripDao.getPointsForTrip(tripId)
        val computedDistanceKm = computeDistanceKm(points).coerceAtLeast(trip.distanceKm)
        val maxSpeedKmh = (points.maxOfOrNull { it.speed * 3.6f } ?: 0f).coerceAtLeast(trip.maxSpeed)
        val totalSec = ((endTime - trip.startTime) / 1000L).coerceAtLeast(0L)
        val movingSec = computeMovingTimeSec(points).coerceAtLeast(trip.movingTimeSec).coerceAtMost(totalSec.coerceAtLeast(trip.movingTimeSec))
        val stoppedSec = (totalSec - movingSec).coerceAtLeast(0L)

        // Discard micro trips (<200m or <60s) when auto-cleanup is enabled
        if (deleteIfTooShort && (computedDistanceKm < 0.2 || totalSec < 60L)) {
            tripDao.deleteTripById(tripId)
            return@withContext null
        }

        val avgSpeedKmh = if (movingSec > 0L) {
            (computedDistanceKm / (movingSec / 3600.0)).toFloat()
        } else 0f

        val finalized = trip.copy(
            endTime = endTime,
            distanceKm = computedDistanceKm,
            maxSpeed = maxSpeedKmh,
            avgSpeed = avgSpeedKmh,
            movingTimeSec = movingSec,
            stoppedTimeSec = stoppedSec,
            status = "COMPLETED",
            isFinished = true
        )
        tripDao.updateTrip(finalized)
        prefsRepo.addTripDistanceToOdometer(computedDistanceKm)
        finalized to points.size
    }

    suspend fun deleteTrip(tripId: Long) = withContext(Dispatchers.IO) {
        tripDao.deleteTripById(tripId)
    }

    suspend fun restoreDeletedTrip(trip: TripEntity, points: List<TripPointEntity>) = withContext(Dispatchers.IO) {
        val insertedId = tripDao.insertTrip(trip)
        if (points.isNotEmpty()) {
            tripDao.insertPoints(points.map { it.copy(id = 0L, tripId = insertedId) })
        }
    }

    suspend fun getTripWithPoints(tripId: Long): Pair<TripEntity, List<TripPointEntity>>? = withContext(Dispatchers.IO) {
        val trip = tripDao.getTripById(tripId) ?: return@withContext null
        val points = tripDao.getPointsForTrip(tripId)
        trip to points
    }

    suspend fun getAllTripsWithPoints(): List<Pair<TripEntity, List<TripPointEntity>>> = withContext(Dispatchers.IO) {
        tripDao.getAllTripsSnapshot().map { trip ->
            trip to tripDao.getPointsForTrip(trip.id)
        }
    }

    suspend fun logCrashEvent(
        peakGForce: Float,
        speedDropKmh: Float,
        outcome: String,
        isTestMode: Boolean,
        lat: Double,
        lng: Double
    ) = withContext(Dispatchers.IO) {
        crashLogDao.insertLog(
            CrashLogEntity(
                timestamp = System.currentTimeMillis(),
                peakGForce = peakGForce,
                speedDropKmh = speedDropKmh,
                outcome = outcome,
                isTestMode = isTestMode,
                lat = lat,
                lng = lng
            )
        )
    }

    companion object {
        fun computeDistanceKm(points: List<TripPointEntity>): Double {
            if (points.size < 2) return 0.0
            var totalMeters = 0.0
            for (i in 1 until points.size) {
                val segMeters = haversineMeters(
                    points[i - 1].lat, points[i - 1].lng,
                    points[i].lat, points[i].lng
                )
                val dtSec = ((points[i].timestamp - points[i - 1].timestamp) / 1000.0).coerceAtLeast(1.0)
                // Ignore unrealistic GPS jumps (>200 m in 1 second)
                if (segMeters / dtSec <= 200.0) {
                    totalMeters += segMeters
                }
            }
            return totalMeters / 1000.0
        }

        fun computeMovingTimeSec(points: List<TripPointEntity>): Long {
            if (points.size < 2) return 0L
            var movingMs = 0L
            for (i in 1 until points.size) {
                val dt = (points[i].timestamp - points[i - 1].timestamp).coerceIn(0L, 15_000L)
                // >= 3 km/h (~0.833 m/s)
                if (points[i].speed >= 0.833f || points[i - 1].speed >= 0.833f) {
                    movingMs += dt
                }
            }
            return movingMs / 1000L
        }

        fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLng / 2) * sin(dLng / 2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return r * c
        }
    }
}
