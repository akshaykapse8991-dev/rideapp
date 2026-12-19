package com.example.ride

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Multi-stage motorcycle crash detector requiring ALL three conditions:
 * 1. Acceleration spike above configured threshold (default ~4.0g).
 * 2. Speed drops from > 25 km/h to near zero (< 5 km/h) within 3 seconds of impact.
 * 3. Post-impact stillness (< 3 km/h and minimal linear acceleration variance) for 10 seconds.
 */
class CrashDetector(
    private val onCrashConfirmed: (peakGForce: Float, speedDropKmh: Float) -> Unit
) {
    private enum class Stage {
        MONITORING,
        WAIT_FOR_STOP,
        WAIT_FOR_STILLNESS
    }

    private var stage = Stage.MONITORING
    private var gThreshold: Float = 4.0f
    private var recentMaxSpeedMps: Float = 0f
    private var lastHighSpeedTimestampMs: Long = 0L

    private var impactTimestampMs: Long = 0L
    private var peakGForce: Float = 0f
    private var speedBeforeImpactKmh: Float = 0f
    private var stillnessStartMs: Long = 0L
    private var stationaryAccelInStopWindowStartMs: Long = 0L
    private var latestSpeedMps: Float = 0f

    val currentThresholdG: Float get() = gThreshold
    val currentStageName: String get() = stage.name

    fun setSensitivityG(thresholdG: Float) {
        gThreshold = thresholdG.coerceIn(2.5f, 6.5f)
    }

    fun reset() {
        stage = Stage.MONITORING
        impactTimestampMs = 0L
        peakGForce = 0f
        speedBeforeImpactKmh = 0f
        stillnessStartMs = 0L
        stationaryAccelInStopWindowStartMs = 0L
    }

    fun onLocationSpeed(speedMps: Float, nowMs: Long = System.currentTimeMillis()) {
        latestSpeedMps = speedMps
        if (speedMps >= HIGH_SPEED_THRESHOLD_MPS) {
            recentMaxSpeedMps = speedMps
            lastHighSpeedTimestampMs = nowMs
        } else if (nowMs - lastHighSpeedTimestampMs > 4_000L && stage == Stage.MONITORING) {
            recentMaxSpeedMps = speedMps
        }

        when (stage) {
            Stage.MONITORING -> Unit
            Stage.WAIT_FOR_STOP -> {
                if (nowMs - impactTimestampMs > STOP_WINDOW_MS) {
                    reset()
                } else if (speedMps <= NEAR_ZERO_SPEED_MPS) {
                    stage = Stage.WAIT_FOR_STILLNESS
                    stillnessStartMs = nowMs
                    stationaryAccelInStopWindowStartMs = 0L
                }
            }
            Stage.WAIT_FOR_STILLNESS -> {
                if (speedMps > MOVING_ABORT_MPS) {
                    // Rider started moving again; cancel false positive.
                    reset()
                } else if (nowMs - stillnessStartMs >= STILLNESS_DURATION_MS) {
                    val dropKmh = (speedBeforeImpactKmh - (speedMps * 3.6f)).coerceAtLeast(0f)
                    val capturedPeakG = peakGForce
                    reset()
                    onCrashConfirmed(capturedPeakG, dropKmh)
                }
            }
        }
    }

    fun onAccelerometerSample(
        ax: Float,
        ay: Float,
        az: Float,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val totalG = sqrt(ax * ax + ay * ay + az * az) / GRAVITY

        when (stage) {
            Stage.MONITORING -> {
                val hadRidingSpeed = recentMaxSpeedMps >= HIGH_SPEED_THRESHOLD_MPS &&
                    (nowMs - lastHighSpeedTimestampMs <= 4_000L)
                if (totalG >= gThreshold && hadRidingSpeed) {
                    stage = Stage.WAIT_FOR_STOP
                    impactTimestampMs = nowMs
                    peakGForce = totalG
                    speedBeforeImpactKmh = recentMaxSpeedMps * 3.6f
                    stationaryAccelInStopWindowStartMs = 0L
                    if (latestSpeedMps <= NEAR_ZERO_SPEED_MPS) {
                        stage = Stage.WAIT_FOR_STILLNESS
                        stillnessStartMs = nowMs
                    }
                }
            }
            Stage.WAIT_FOR_STOP -> {
                if (totalG > peakGForce) peakGForce = totalG
                val deviationFromOneG = abs(totalG - 1.0f)
                if (deviationFromOneG <= STOP_WINDOW_STILL_TOLERANCE_G) {
                    if (stationaryAccelInStopWindowStartMs == 0L) {
                        stationaryAccelInStopWindowStartMs = nowMs
                    } else if (nowMs - stationaryAccelInStopWindowStartMs >= STOP_WINDOW_ACCEL_STILL_MS) {
                        // GPS went dark or froze under an overpass after impact, yet bike is dead-still at ~1g.
                        latestSpeedMps = 0f
                        stage = Stage.WAIT_FOR_STILLNESS
                        stillnessStartMs = stationaryAccelInStopWindowStartMs
                        stationaryAccelInStopWindowStartMs = 0L
                        return
                    }
                } else {
                    stationaryAccelInStopWindowStartMs = 0L
                }
                if (nowMs - impactTimestampMs > STOP_WINDOW_MS) {
                    reset()
                }
            }
            Stage.WAIT_FOR_STILLNESS -> {
                val deviationFromOneG = abs(totalG - 1.0f)
                if (deviationFromOneG > STILLNESS_ACCEL_TOLERANCE_G || latestSpeedMps > MOVING_ABORT_MPS) {
                    // Noticeable bike/rider movement resets the stillness timer
                    if (latestSpeedMps > MOVING_ABORT_MPS) {
                        reset()
                    } else {
                        stillnessStartMs = nowMs
                    }
                } else if (nowMs - stillnessStartMs >= STILLNESS_DURATION_MS) {
                    val dropKmh = (speedBeforeImpactKmh - (latestSpeedMps * 3.6f)).coerceAtLeast(0f)
                    val capturedPeakG = peakGForce
                    reset()
                    onCrashConfirmed(capturedPeakG, dropKmh)
                }
            }
        }
    }

    companion object {
        private const val GRAVITY = 9.80665f
        private const val HIGH_SPEED_THRESHOLD_MPS = 25f / 3.6f // 25 km/h
        private const val NEAR_ZERO_SPEED_MPS = 5f / 3.6f      // < 5 km/h
        private const val MOVING_ABORT_MPS = 3.5f / 3.6f       // < 3.5 km/h stillness
        private const val STOP_WINDOW_MS = 3_000L
        private const val STOP_WINDOW_ACCEL_STILL_MS = 2_600L
        private const val STOP_WINDOW_STILL_TOLERANCE_G = 0.12f
        private const val STILLNESS_DURATION_MS = 10_000L
        private const val STILLNESS_ACCEL_TOLERANCE_G = 0.25f
    }
}
