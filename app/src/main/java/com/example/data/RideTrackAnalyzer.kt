package com.example.data

import com.example.data.db.TripEntity
import com.example.data.db.TripPointEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

data class PostRideAnalysis(
    val pointCount: Int,
    val totalDurationSec: Long,
    val movingDurationSec: Long,
    val stoppedDurationSec: Long,
    val distanceKm: Double,
    val avgSpeedKmh: Float,
    val maxSpeedKmh: Float,
    val p95SpeedKmh: Float,
    val hasElevation: Boolean,
    val minElevationM: Double,
    val maxElevationM: Double,
    val elevationGainM: Double,
    val elevationLossM: Double,
    val avgAccuracyM: Float,
    val sampleIntervalSec: Float,
    val stoppedPercent: Int,
    val cruisePercent: Int,
    val highwayPercent: Int,
    val speedSeriesKmh: List<Float>,
    val timeWindowLabel: String,
    val startCoordLabel: String,
    val endCoordLabel: String
)

object RideTrackAnalyzer {

    fun analyze(trip: TripEntity?, points: List<TripPointEntity>): PostRideAnalysis {
        if (trip == null && points.isEmpty()) {
            return PostRideAnalysis(
                pointCount = 0,
                totalDurationSec = 0L,
                movingDurationSec = 0L,
                stoppedDurationSec = 0L,
                distanceKm = 0.0,
                avgSpeedKmh = 0f,
                maxSpeedKmh = 0f,
                p95SpeedKmh = 0f,
                hasElevation = false,
                minElevationM = 0.0,
                maxElevationM = 0.0,
                elevationGainM = 0.0,
                elevationLossM = 0.0,
                avgAccuracyM = 0f,
                sampleIntervalSec = 0f,
                stoppedPercent = 0,
                cruisePercent = 0,
                highwayPercent = 0,
                speedSeriesKmh = emptyList(),
                timeWindowLabel = "--",
                startCoordLabel = "--",
                endCoordLabel = "--"
            )
        }

        val ordered = if (points.size >= 2) points.sortedBy { it.timestamp } else points
        val startMs = trip?.startTime ?: ordered.firstOrNull()?.timestamp ?: 0L
        val endMs = when {
            trip != null && trip.endTime > startMs -> trip.endTime
            ordered.lastOrNull() != null -> ordered.last().timestamp.coerceAtLeast(startMs)
            else -> startMs
        }
        val totalSec = ((endMs - startMs) / 1000L).coerceAtLeast(0L)
        val computedDist = TripRepository.computeDistanceKm(ordered)
        val distanceKm = (trip?.distanceKm ?: 0.0).coerceAtLeast(computedDist)

        val computedMovingSec = TripRepository.computeMovingTimeSec(ordered)
        val movingSec = when {
            trip != null && trip.movingTimeSec > 0L -> trip.movingTimeSec
            else -> computedMovingSec
        }.coerceAtMost(totalSec.coerceAtLeast(computedMovingSec))
        val stoppedSec = (trip?.stoppedTimeSec ?: (totalSec - movingSec)).coerceAtLeast(0L)

        val speedsKmh = ordered.map { (it.speed * 3.6f).coerceAtLeast(0f) }
        val maxKmh = maxOf(trip?.maxSpeed ?: 0f, speedsKmh.maxOrNull() ?: 0f)
        val avgKmh = when {
            trip != null && trip.avgSpeed > 0f -> trip.avgSpeed
            movingSec > 0L -> (distanceKm / (movingSec / 3600.0)).toFloat()
            speedsKmh.isNotEmpty() -> speedsKmh.average().toFloat()
            else -> 0f
        }
        val p95Kmh = if (speedsKmh.isEmpty()) {
            0f
        } else {
            val sorted = speedsKmh.sorted()
            val idx = ((sorted.size - 1) * 0.95).toInt().coerceIn(0, sorted.lastIndex)
            sorted[idx]
        }

        val withAlt = ordered.filter { it.hasAltitude }
        val hasElevation = withAlt.isNotEmpty()
        val minAlt = withAlt.minOfOrNull { it.altitudeM } ?: 0.0
        val maxAlt = withAlt.maxOfOrNull { it.altitudeM } ?: 0.0
        val elevGain = GpxExporter.computeElevationGainMeters(ordered)
        val elevLoss = computeElevationLossMeters(withAlt)

        val validAccuracies = ordered.map { it.accuracyM }.filter { it > 0f }
        val avgAccuracyM = if (validAccuracies.isNotEmpty()) validAccuracies.average().toFloat() else 0f

        val sampleIntervalSec = if (ordered.size >= 2) {
            val spanSec = ((ordered.last().timestamp - ordered.first().timestamp) / 1000.0).coerceAtLeast(1.0)
            (spanSec / (ordered.size - 1)).toFloat()
        } else 0f

        var stoppedCount = 0
        var cruiseCount = 0
        var highwayCount = 0
        for (spd in speedsKmh) {
            when {
                spd < 3.0f -> stoppedCount++
                spd < 60.0f -> cruiseCount++
                else -> highwayCount++
            }
        }
        val totalPts = speedsKmh.size.coerceAtLeast(1)
        val stoppedPct = ((stoppedCount * 100.0) / totalPts).toInt()
        val highwayPct = ((highwayCount * 100.0) / totalPts).toInt()
        val cruisePct = if (speedsKmh.isEmpty()) 0 else (100 - stoppedPct - highwayPct).coerceAtLeast(0)

        val series = downsampleSpeedSeries(speedsKmh, maxBars = 48)

        val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
        val timeWindow = if (startMs > 0L) {
            val startStr = timeFmt.format(Date(startMs))
            val endStr = if (endMs > startMs) timeFmt.format(Date(endMs)) else "Active"
            "$startStr – $endStr"
        } else "--"

        val firstPt = ordered.firstOrNull()
        val lastPt = ordered.lastOrNull()
        val startCoord = firstPt?.let {
            String.format(Locale.US, "%.4f, %.4f", it.lat, it.lng)
        } ?: "--"
        val endCoord = lastPt?.let {
            String.format(Locale.US, "%.4f, %.4f", it.lat, it.lng)
        } ?: "--"

        return PostRideAnalysis(
            pointCount = ordered.size,
            totalDurationSec = totalSec,
            movingDurationSec = movingSec,
            stoppedDurationSec = stoppedSec,
            distanceKm = distanceKm,
            avgSpeedKmh = avgKmh,
            maxSpeedKmh = maxKmh,
            p95SpeedKmh = p95Kmh,
            hasElevation = hasElevation,
            minElevationM = minAlt,
            maxElevationM = maxAlt,
            elevationGainM = elevGain,
            elevationLossM = elevLoss,
            avgAccuracyM = avgAccuracyM,
            sampleIntervalSec = sampleIntervalSec,
            stoppedPercent = stoppedPct,
            cruisePercent = cruisePct,
            highwayPercent = highwayPct,
            speedSeriesKmh = series,
            timeWindowLabel = timeWindow,
            startCoordLabel = startCoord,
            endCoordLabel = endCoord
        )
    }

    private fun computeElevationLossMeters(withEle: List<TripPointEntity>): Double {
        if (withEle.size < 2) return 0.0
        var loss = 0.0
        var lastEle = withEle.first().altitudeM
        for (i in 1 until withEle.size) {
            val diff = lastEle - withEle[i].altitudeM
            if (diff >= 1.5) {
                loss += diff
                lastEle = withEle[i].altitudeM
            } else if (diff <= -1.5) {
                lastEle = withEle[i].altitudeM
            }
        }
        return loss
    }

    private fun downsampleSpeedSeries(speeds: List<Float>, maxBars: Int): List<Float> {
        if (speeds.isEmpty() || maxBars <= 0) return emptyList()
        if (speeds.size <= maxBars) return speeds
        val bucketSize = ceil(speeds.size.toDouble() / maxBars.toDouble()).toInt().coerceAtLeast(1)
        return speeds.chunked(bucketSize).map { bucket ->
            bucket.average().toFloat()
        }
    }
}
