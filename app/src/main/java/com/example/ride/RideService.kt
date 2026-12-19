package com.example.ride

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.RideModeApp
import com.example.data.TripRepository
import com.example.data.db.TripEntity
import com.example.data.db.TripPointEntity
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

class RideService : Service(), SensorEventListener {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var app: RideModeApp
    private lateinit var fusedClient: FusedLocationProviderClient
    private lateinit var sensorManager: SensorManager
    private var wakeLock: PowerManager.WakeLock? = null

    private var batchJob: Job? = null
    private var timerJob: Job? = null
    private var crashCountdownJob: Job? = null
    private var toneGenerator: ToneGenerator? = null

    private val pendingPoints = mutableListOf<TripPointEntity>()
    private val pendingAutoStreakPoints = mutableListOf<TripPointEntity>()

    private var activeTripEntity: TripEntity? = null
    private var lastRecordedLocation: Location? = null
    private var lastLoggedPointLocation: Location? = null
    private var lastPointLoggedAtMs: Long = 0L
    private var lastNotifUpdateSec: Long = -5L
    private var phase: RidePhase = RidePhase.IDLE

    // Auto-start pending confirmation tracking
    private var pendingStartedAtMs: Long = 0L
    private var fastStreakStartedAtMs: Long = 0L
    private var fastStreakMeters: Double = 0.0
    private var lastPendingLocation: Location? = null

    // Auto-stop tracking while RIDING
    private var lowSpeedSinceMs: Long = 0L
    private var vehicleExitReceivedAtMs: Long = 0L

    private var cachedAutoStartEnabled: Boolean = false
    private var cachedStartThresholdKmh: Int = 15
    private var cachedAutoStopMinutes: Int = 5
    private var cachedCrashDetectionEnabled: Boolean = true
    private var cachedCrashCountdownSec: Int = 30
    private var isAccelRegistered: Boolean = false

    private lateinit var crashDetector: CrashDetector
    private lateinit var sosSmsDispatcher: SosSmsDispatcher

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            handleLocation(loc)
        }
    }

    override fun onCreate() {
        super.onCreate()
        app = application as RideModeApp
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sosSmsDispatcher = SosSmsDispatcher(this)
        crashDetector = CrashDetector { peakG, speedDrop ->
            serviceScope.launch {
                val settings = app.preferencesRepository.settingsFlow.first()
                if (settings.crashDetectionEnabled) {
                    triggerCrashAlert(
                        peakG = peakG,
                        speedDropKmh = speedDrop,
                        isTestMode = settings.crashTestMode
                    )
                }
            }
        }

        createNotificationChannel()
        serviceScope.launch {
            app.preferencesRepository.settingsFlow.collect { settings ->
                crashDetector.setSensitivityG(settings.crashSensitivity.gThreshold)
                cachedAutoStartEnabled = settings.autoStartEnabled
                cachedStartThresholdKmh = settings.autoStartSpeedKmh
                cachedAutoStopMinutes = settings.autoStopMinutes
                cachedCrashDetectionEnabled = settings.crashDetectionEnabled
                cachedCrashCountdownSec = settings.crashCountdownSeconds.coerceIn(10, 60)

                if (phase == RidePhase.RIDING) {
                    if (settings.crashDetectionEnabled) {
                        registerCrashAccelerometer()
                    } else {
                        unregisterCrashAccelerometer()
                    }
                }
            }
        }

        // Recover an unfinished trip if the process/service was killed mid-ride
        serviceScope.launch {
            recoverActiveTripIfPresent()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_RIDE -> beginManualRide()
            ACTION_STOP_RIDE -> stopRide(discard = false)
            ACTION_UNDO_RIDE -> stopRide(discard = true)
            ACTION_AUTO_PENDING -> beginPendingAutoMode()
            ACTION_AUTO_EXIT -> onVehicleExitSignal()
            ACTION_SIMULATE_CRASH -> {
                serviceScope.launch {
                    val settings = app.preferencesRepository.settingsFlow.first()
                    triggerCrashAlert(
                        peakG = settings.crashSensitivity.gThreshold + 0.4f,
                        speedDropKmh = 38f,
                        isTestMode = true
                    )
                }
            }
            ACTION_MANUAL_SOS -> {
                serviceScope.launch {
                    val settings = app.preferencesRepository.settingsFlow.first()
                    triggerCrashAlert(
                        peakG = 0f,
                        speedDropKmh = 0f,
                        isTestMode = settings.crashTestMode
                    )
                }
            }
            ACTION_SEND_SOS_NOW -> sendSosNow()
            ACTION_CANCEL_CRASH -> {
                val byVoice = intent.getBooleanExtra(EXTRA_CANCEL_BY_VOICE, false)
                cancelCrashAlert(byVoice)
            }
            else -> {
                serviceScope.launch {
                    if (!recoverActiveTripIfPresent()) {
                        ensureForegroundNotification("RideMode Standby", isAutoStarted = false)
                    }
                }
            }
        }
        return START_STICKY
    }

    private suspend fun recoverActiveTripIfPresent(): Boolean {
        val recovered = app.tripRepository.recoverUnfinishedTrip() ?: return false
        val (trip, points) = recovered
        activeTripEntity = trip
        phase = RidePhase.RIDING
        lowSpeedSinceMs = 0L
        vehicleExitReceivedAtMs = 0L
        lastRecordedLocation = points.lastOrNull()?.let { pt ->
            Location("recovered").apply {
                latitude = pt.lat
                longitude = pt.lng
                speed = pt.speed
                time = pt.timestamp
            }
        }
        val elapsed = ((System.currentTimeMillis() - trip.startTime) / 1000L).coerceAtLeast(0L)
        app.rideRepository.updateState {
            it.copy(
                isRiding = true,
                ridePhase = RidePhase.RIDING,
                startedAuto = trip.startedAuto,
                activeTripId = trip.id,
                distanceKm = trip.distanceKm,
                maxSpeedKmh = trip.maxSpeed,
                movingTimeSec = trip.movingTimeSec,
                elapsedSec = elapsed,
                loggedPointCount = points.size,
                lastCompletedTripId = null,
                lastCompletedTripSummary = null
            )
        }
        activateTrackingHardware(
            notificationText = if (trip.startedAuto) "Ride started automatically" else "Ride Active — Tracking & Safety ON",
            isAutoStarted = trip.startedAuto
        )
        return true
    }

    private fun beginPendingAutoMode() {
        if (phase == RidePhase.RIDING || app.rideRepository.rideState.value.isRiding) {
            // Reset vehicle-exit timer if rider resumed riding inside another trip
            vehicleExitReceivedAtMs = 0L
            return
        }
        serviceScope.launch {
            val settings = app.preferencesRepository.settingsFlow.first()
            cachedAutoStartEnabled = settings.autoStartEnabled
            cachedStartThresholdKmh = settings.autoStartSpeedKmh
            cachedAutoStopMinutes = settings.autoStopMinutes
            if (!settings.autoStartEnabled) {
                stopSelf()
                return@launch
            }

            phase = RidePhase.PENDING_AUTO
            pendingStartedAtMs = System.currentTimeMillis()
            fastStreakStartedAtMs = 0L
            fastStreakMeters = 0.0
            lastPendingLocation = null
            pendingAutoStreakPoints.clear()

            app.rideRepository.updateState {
                it.copy(
                    isRiding = false,
                    ridePhase = RidePhase.PENDING_AUTO,
                    startedAuto = true,
                    sosDispatchedBanner = null
                )
            }

            ensureForegroundNotification("Detecting ride speed...", isAutoStarted = false)
            startLocationUpdates()
            startTimersAndBatching(isPendingOnly = true)
        }
    }

    private fun onVehicleExitSignal() {
        if (phase == RidePhase.PENDING_AUTO) {
            cancelPendingAutoMode()
        } else if (phase == RidePhase.RIDING) {
            vehicleExitReceivedAtMs = System.currentTimeMillis()
        }
    }

    private fun cancelPendingAutoMode() {
        phase = RidePhase.IDLE
        pendingAutoStreakPoints.clear()
        lastPendingLocation = null
        timerJob?.cancel()
        stopLocationUpdates()
        app.rideRepository.resetRideMetrics()
        ServiceCompat.stopForeground(this@RideService, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun beginManualRide() {
        if (phase == RidePhase.RIDING && app.rideRepository.rideState.value.isRiding) {
            activateTrackingHardware("Ride Active — Tracking & Safety ON", isAutoStarted = false)
            return
        }
        serviceScope.launch {
            val now = System.currentTimeMillis()
            val tripId = app.tripRepository.startNewTrip(startTime = now, startedAuto = false)
            phase = RidePhase.RIDING
            activeTripEntity = TripEntity(
                id = tripId,
                startTime = now,
                startedAuto = false,
                status = "ACTIVE",
                isFinished = false
            )
            pendingPoints.clear()
            pendingAutoStreakPoints.clear()
            lastRecordedLocation = null
            lastLoggedPointLocation = null
            lastPointLoggedAtMs = 0L
            lastNotifUpdateSec = -5L
            lowSpeedSinceMs = 0L
            vehicleExitReceivedAtMs = 0L
            crashDetector.reset()

            app.rideRepository.updateState {
                it.copy(
                    isRiding = true,
                    ridePhase = RidePhase.RIDING,
                    startedAuto = false,
                    activeTripId = tripId,
                    distanceKm = 0.0,
                    elapsedSec = 0L,
                    movingTimeSec = 0L,
                    maxSpeedKmh = 0f,
                    loggedPointCount = 0,
                    lastCompletedTripId = null,
                    lastCompletedTripSummary = null,
                    sosDispatchedBanner = null
                )
            }
            activateTrackingHardware("Ride Active — Tracking & Safety ON", isAutoStarted = false)
        }
    }

    private fun confirmAutoRide() {
        if (phase == RidePhase.RIDING) return
        serviceScope.launch {
            val buffered = pendingAutoStreakPoints.toList()
            pendingAutoStreakPoints.clear()
            val trueStartMs = buffered.firstOrNull()?.timestamp ?: System.currentTimeMillis()
            val tripId = app.tripRepository.startNewTrip(startTime = trueStartMs, startedAuto = true)
            val initialDistKm = fastStreakMeters / 1000.0
            val maxSpd = buffered.maxOfOrNull { it.speed * 3.6f } ?: 0f

            phase = RidePhase.RIDING
            activeTripEntity = TripEntity(
                id = tripId,
                startTime = trueStartMs,
                distanceKm = initialDistKm,
                maxSpeed = maxSpd,
                startedAuto = true,
                status = "ACTIVE",
                isFinished = false
            )
            pendingPoints.clear()
            if (buffered.isNotEmpty()) {
                val mapped = buffered.map { it.copy(tripId = tripId) }
                app.tripRepository.appendPointsBatch(tripId, mapped, activeTripEntity)
            }
            lastRecordedLocation = lastPendingLocation
            lastLoggedPointLocation = lastPendingLocation
            lastPointLoggedAtMs = buffered.lastOrNull()?.timestamp ?: 0L
            lastNotifUpdateSec = -5L
            lastPendingLocation = null
            lowSpeedSinceMs = 0L
            vehicleExitReceivedAtMs = 0L
            crashDetector.reset()

            val elapsed = ((System.currentTimeMillis() - trueStartMs) / 1000L).coerceAtLeast(0L)
            app.rideRepository.updateState {
                it.copy(
                    isRiding = true,
                    ridePhase = RidePhase.RIDING,
                    startedAuto = true,
                    activeTripId = tripId,
                    distanceKm = initialDistKm,
                    elapsedSec = elapsed,
                    movingTimeSec = 20L,
                    maxSpeedKmh = maxSpd,
                    loggedPointCount = buffered.size,
                    lastCompletedTripId = null,
                    lastCompletedTripSummary = null,
                    sosDispatchedBanner = null
                )
            }
            app.voiceNavigator.speakPriority("Ride started automatically.")
            activateTrackingHardware("Ride started automatically", isAutoStarted = true)
        }
    }

    private fun activateTrackingHardware(notificationText: String, isAutoStarted: Boolean) {
        ensureForegroundNotification(notificationText, isAutoStarted = isAutoStarted)
        acquireRideWakeLock()
        startLocationUpdates()
        registerCrashAccelerometer()
        startTimersAndBatching(isPendingOnly = false)
    }

    private fun stopRide(discard: Boolean) {
        val tripId = activeTripEntity?.id ?: app.rideRepository.rideState.value.activeTripId
        val wasStartedAuto = activeTripEntity?.startedAuto == true
        phase = RidePhase.IDLE
        releaseRideWakeLock()
        stopLocationUpdates()
        unregisterCrashAccelerometer()
        batchJob?.cancel()
        timerJob?.cancel()
        pendingAutoStreakPoints.clear()

        serviceScope.launch {
            var completedId: Long? = null
            var completedSummary: String? = null
            withContext(NonCancellable) {
                if (tripId != null) {
                    if (discard) {
                        synchronized(pendingPoints) { pendingPoints.clear() }
                        app.tripRepository.deleteTrip(tripId)
                        if (wasStartedAuto) {
                            app.voiceNavigator.speak("Auto ride discarded.")
                        }
                    } else {
                        flushPendingPoints()
                        val finalized = app.tripRepository.finalizeTrip(
                            tripId = tripId,
                            deleteIfTooShort = wasStartedAuto
                        )
                        if (finalized != null) {
                            val (savedTrip, pointCount) = finalized
                            completedId = savedTrip.id
                            completedSummary = String.format(
                                Locale.US,
                                "%.2f km • %d pts",
                                savedTrip.distanceKm,
                                pointCount
                            )
                        }
                        if (wasStartedAuto) {
                            app.voiceNavigator.speak("Ride ended and saved.")
                        }
                    }
                }
            }
            activeTripEntity = null
            lastRecordedLocation = null
            lastLoggedPointLocation = null
            lastPointLoggedAtMs = 0L
            lowSpeedSinceMs = 0L
            vehicleExitReceivedAtMs = 0L
            app.rideRepository.resetRideMetrics(
                completedTripId = completedId,
                completedSummary = completedSummary
            )
            ServiceCompat.stopForeground(this@RideService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun ensureForegroundNotification(contentText: String, isAutoStarted: Boolean) {
        val notification = buildNotification(contentText, isAutoStarted)
        val hasLocation = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && hasLocation) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }

        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        } catch (_: SecurityException) {
            stopSelf()
        }
    }

    private fun acquireRideWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RideMode::ActiveRideWakeLock").apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L)
        }
    }

    private fun releaseRideWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        val hasFine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(500L)
            .build()
        fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
    }

    private fun stopLocationUpdates() {
        fusedClient.removeLocationUpdates(locationCallback)
    }

    private fun registerCrashAccelerometer() {
        if (!cachedCrashDetectionEnabled) {
            unregisterCrashAccelerometer()
            return
        }
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel == null) {
            app.rideRepository.updateState { it.copy(isCrashDetectionActive = false) }
            return
        }
        if (!isAccelRegistered) {
            sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
            isAccelRegistered = true
        }
        app.rideRepository.updateState { it.copy(isCrashDetectionActive = true) }
    }

    private fun unregisterCrashAccelerometer() {
        if (isAccelRegistered) {
            sensorManager.unregisterListener(this)
            isAccelRegistered = false
        }
        app.rideRepository.updateState { it.copy(isCrashDetectionActive = false) }
    }

    private fun startTimersAndBatching(isPendingOnly: Boolean) {
        timerJob?.cancel()
        timerJob = serviceScope.launch {
            while (isActive) {
                delay(1_000L)
                val now = System.currentTimeMillis()
                if (phase == RidePhase.PENDING_AUTO) {
                    // Timeout after 2 minutes if 20s speed streak wasn't achieved
                    if (now - pendingStartedAtMs >= PENDING_TIMEOUT_MS) {
                        cancelPendingAutoMode()
                        return@launch
                    }
                    if (fastStreakStartedAtMs > 0L && now - fastStreakStartedAtMs >= CONFIRM_STREAK_MS) {
                        confirmAutoRide()
                    }
                    continue
                }

                val trip = activeTripEntity
                if (trip != null && phase == RidePhase.RIDING) {
                    val elapsed = ((now - trip.startTime) / 1000L).coerceAtLeast(0L)
                    val speedMps = app.rideRepository.rideState.value.speedMps
                    val speedKmh = speedMps * 3.6f
                    val movingInc = if (speedKmh >= 3.0f) 1L else 0L
                    app.rideRepository.updateState {
                        it.copy(
                            elapsedSec = elapsed,
                            movingTimeSec = it.movingTimeSec + movingInc
                        )
                    }
                    activeTripEntity = trip.copy(movingTimeSec = app.rideRepository.rideState.value.movingTimeSec)

                    if (elapsed - lastNotifUpdateSec >= 5L) {
                        lastNotifUpdateSec = elapsed
                        val snap = app.rideRepository.rideState.value
                        val mins = elapsed / 60L
                        val secs = elapsed % 60L
                        val timeText = if (mins >= 60L) {
                            String.format(Locale.US, "%d:%02d:%02d", mins / 60L, mins % 60L, secs)
                        } else {
                            String.format(Locale.US, "%02d:%02d", mins, secs)
                        }
                        val notifText = String.format(
                            Locale.US,
                            "Tracking • %.2f km • %d pts • %s",
                            snap.distanceKm,
                            snap.loggedPointCount,
                            timeText
                        )
                        val nm = getSystemService(NotificationManager::class.java)
                        nm.notify(NOTIFICATION_ID, buildNotification(notifText, trip.startedAuto))
                    }

                    // Auto-stop monitoring (never split under 5 minutes for short fuel/traffic stops)
                    if (cachedAutoStartEnabled || trip.startedAuto) {
                        if (speedKmh < 3.0f) {
                            if (lowSpeedSinceMs == 0L) lowSpeedSinceMs = now
                            val stoppedForMs = now - lowSpeedSinceMs
                            val stopThresholdMs = cachedAutoStopMinutes.coerceAtLeast(2) * 60_000L
                            val exitStoppedEnough = vehicleExitReceivedAtMs > 0L &&
                                (now - maxOf(lowSpeedSinceMs, vehicleExitReceivedAtMs)) >= EXIT_STOP_MS
                            if (stoppedForMs >= stopThresholdMs || exitStoppedEnough) {
                                stopRide(discard = false)
                                return@launch
                            }
                        } else {
                            lowSpeedSinceMs = 0L
                            vehicleExitReceivedAtMs = 0L
                        }
                    }
                }
            }
        }

        if (isPendingOnly) return

        // Flush buffered points to Room off main thread every 10 seconds
        batchJob?.cancel()
        batchJob = serviceScope.launch {
            while (isActive) {
                delay(10_000L)
                flushPendingPoints()
            }
        }
    }

    private suspend fun flushPendingPoints() {
        val tripId = activeTripEntity?.id ?: return
        val copy = synchronized(pendingPoints) {
            if (pendingPoints.isEmpty()) emptyList()
            else pendingPoints.toList().also { pendingPoints.clear() }
        }
        val state = app.rideRepository.rideState.value
        val updatedTrip = activeTripEntity?.copy(
            distanceKm = state.distanceKm,
            maxSpeed = state.maxSpeedKmh,
            movingTimeSec = state.movingTimeSec
        )
        activeTripEntity = updatedTrip
        if (copy.isNotEmpty() || updatedTrip != null) {
            app.tripRepository.appendPointsBatch(tripId, copy, updatedTrip)
        }
    }

    private fun handleLocation(location: Location) {
        val now = System.currentTimeMillis()
        val speedMps = if (location.hasSpeed()) location.speed.coerceAtLeast(0f) else 0f
        val speedKmh = speedMps * 3.6f
        val accuracyM = if (location.hasAccuracy()) location.accuracy else 0f

        if (phase == RidePhase.PENDING_AUTO) {
            handlePendingLocation(location, speedMps, speedKmh, accuracyM, now)
            return
        }

        if (phase == RidePhase.RIDING) {
            handleRidingLocation(location, speedMps, speedKmh, accuracyM, now)
        }
    }

    private fun handlePendingLocation(
        location: Location,
        speedMps: Float,
        speedKmh: Float,
        accuracyM: Float,
        now: Long
    ) {
        app.rideRepository.updateState { current ->
            current.copy(
                speedMps = speedMps,
                latitude = location.latitude,
                longitude = location.longitude,
                hasLocationFix = true,
                gpsAccuracyM = accuracyM,
                bearing = if (location.hasBearing()) location.bearing else current.bearing
            )
        }

        if (speedKmh >= cachedStartThresholdKmh) {
            if (fastStreakStartedAtMs == 0L) {
                fastStreakStartedAtMs = now
                fastStreakMeters = 0.0
                pendingAutoStreakPoints.clear()
            } else {
                lastPendingLocation?.let { prev ->
                    fastStreakMeters += TripRepository.haversineMeters(
                        prev.latitude, prev.longitude,
                        location.latitude, location.longitude
                    )
                }
            }
            lastPendingLocation = location
            if (accuracyM <= 75f || !location.hasAccuracy()) {
                pendingAutoStreakPoints.add(
                    TripPointEntity(
                        tripId = 0L,
                        lat = location.latitude,
                        lng = location.longitude,
                        speed = speedMps,
                        timestamp = now,
                        accuracyM = accuracyM,
                        altitudeM = if (location.hasAltitude()) location.altitude else 0.0,
                        hasAltitude = location.hasAltitude(),
                        bearingDeg = if (location.hasBearing()) location.bearing else 0f
                    )
                )
            }
            if (now - fastStreakStartedAtMs >= CONFIRM_STREAK_MS) {
                confirmAutoRide()
            }
        } else {
            // Reset streak if speed dips below threshold
            fastStreakStartedAtMs = 0L
            fastStreakMeters = 0.0
            lastPendingLocation = null
            pendingAutoStreakPoints.clear()
        }
    }

    private fun handleRidingLocation(
        location: Location,
        speedMps: Float,
        speedKmh: Float,
        accuracyM: Float,
        now: Long
    ) {
        crashDetector.onLocationSpeed(speedMps, now)

        val prev = lastRecordedLocation
        val deltaKm = if (prev != null) {
            TripRepository.haversineMeters(
                prev.latitude, prev.longitude,
                location.latitude, location.longitude
            ) / 1000.0
        } else 0.0

        val acceptedDeltaKm = if ((deltaKm > 0.002 || speedMps >= 1.0f) && deltaKm < 0.25) deltaKm else 0.0
        if (acceptedDeltaKm > 0.0 || prev == null) {
            lastRecordedLocation = location
        }

        val tripId = activeTripEntity?.id
        var pointAdded = false
        if (tripId != null && (accuracyM <= 75f || !location.hasAccuracy())) {
            val distFromLastLogged = lastLoggedPointLocation?.let { logged ->
                TripRepository.haversineMeters(
                    logged.latitude, logged.longitude,
                    location.latitude, location.longitude
                )
            } ?: Double.MAX_VALUE
            val shouldLog = lastLoggedPointLocation == null ||
                distFromLastLogged >= 2.0 ||
                (now - lastPointLoggedAtMs) >= 5_000L

            if (shouldLog) {
                var reachedThreshold = false
                synchronized(pendingPoints) {
                    if (pendingPoints.size < MAX_BUFFERED_POINTS) {
                        pendingPoints.add(
                            TripPointEntity(
                                tripId = tripId,
                                lat = location.latitude,
                                lng = location.longitude,
                                speed = speedMps,
                                timestamp = now,
                                accuracyM = accuracyM,
                                altitudeM = if (location.hasAltitude()) location.altitude else 0.0,
                                hasAltitude = location.hasAltitude(),
                                bearingDeg = if (location.hasBearing()) location.bearing else 0f
                            )
                        )
                        lastLoggedPointLocation = location
                        lastPointLoggedAtMs = now
                        pointAdded = true
                        reachedThreshold = pendingPoints.size >= FLUSH_BATCH_THRESHOLD
                    }
                }
                if (reachedThreshold) {
                    serviceScope.launch { flushPendingPoints() }
                }
            }
        }

        app.rideRepository.updateState { current ->
            val newDist = current.distanceKm + acceptedDeltaKm
            val newMax = maxOf(current.maxSpeedKmh, speedKmh)
            current.copy(
                speedMps = speedMps,
                latitude = location.latitude,
                longitude = location.longitude,
                hasLocationFix = true,
                gpsAccuracyM = accuracyM,
                bearing = if (location.hasBearing()) location.bearing else current.bearing,
                distanceKm = newDist,
                maxSpeedKmh = newMax,
                loggedPointCount = current.loggedPointCount + (if (pointAdded) 1 else 0)
            )
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (cachedCrashDetectionEnabled &&
            event.sensor.type == Sensor.TYPE_ACCELEROMETER &&
            app.rideRepository.rideState.value.isRiding
        ) {
            crashDetector.onAccelerometerSample(
                event.values[0],
                event.values[1],
                event.values[2],
                System.currentTimeMillis()
            )
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun triggerCrashAlert(peakG: Float, speedDropKmh: Float, isTestMode: Boolean) {
        if (app.rideRepository.rideState.value.isCrashAlertActive) return

        val totalCountdown = cachedCrashCountdownSec.coerceIn(10, 60)
        app.rideRepository.updateState {
            it.copy(
                isCrashAlertActive = true,
                crashCountdownSec = totalCountdown,
                crashTotalCountdownSec = totalCountdown,
                crashPeakG = peakG,
                crashSpeedDropKmh = speedDropKmh,
                crashIsTestMode = isTestMode,
                sosDispatchedBanner = null
            )
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_CRASH_ALERT, true)
        }
        runCatching { startActivity(launchIntent) }

        postCrashCountdownNotification(totalCountdown, isTestMode)
        app.voiceNavigator.speakPriority("Crash detected. Say I'm OK to cancel.")

        crashCountdownJob?.cancel()
        crashCountdownJob = serviceScope.launch {
            startAlarmEffects()
            for (remaining in totalCountdown downTo 1) {
                app.rideRepository.updateState { it.copy(crashCountdownSec = remaining) }
                postCrashCountdownNotification(remaining, isTestMode)
                vibratePulse()
                delay(1_000L)
                if (!app.rideRepository.rideState.value.isCrashAlertActive) return@launch
            }
            stopAlarmEffects()
            cancelCrashAlertNotification()
            dispatchSos(peakG, speedDropKmh, isTestMode)
        }
    }

    private fun sendSosNow() {
        val state = app.rideRepository.rideState.value
        if (!state.isCrashAlertActive) return
        crashCountdownJob?.cancel()
        stopAlarmEffects()
        cancelCrashAlertNotification()
        serviceScope.launch {
            dispatchSos(state.crashPeakG, state.crashSpeedDropKmh, state.crashIsTestMode)
        }
    }

    private fun cancelCrashAlert(byVoice: Boolean) {
        val state = app.rideRepository.rideState.value
        if (!state.isCrashAlertActive) return
        crashCountdownJob?.cancel()
        stopAlarmEffects()
        cancelCrashAlertNotification()

        val outcome = if (state.crashIsTestMode) {
            "TEST_CANCELLED"
        } else if (byVoice) {
            "CANCELLED_BY_VOICE"
        } else {
            "CANCELLED_BY_USER"
        }

        serviceScope.launch {
            app.tripRepository.logCrashEvent(
                peakGForce = state.crashPeakG,
                speedDropKmh = state.crashSpeedDropKmh,
                outcome = outcome,
                isTestMode = state.crashIsTestMode,
                lat = state.latitude,
                lng = state.longitude
            )
        }

        val resetCountdown = cachedCrashCountdownSec.coerceIn(10, 60)
        app.rideRepository.updateState {
            it.copy(
                isCrashAlertActive = false,
                crashCountdownSec = resetCountdown,
                crashTotalCountdownSec = resetCountdown,
                sosDispatchedBanner = null
            )
        }
        app.voiceNavigator.speakPriority("Alert cancelled.")
    }

    private suspend fun resolveCurrentLocationForSos(): SosLocationSnapshot {
        val state = app.rideRepository.rideState.value
        val stateSnapshot = SosLocationSnapshot(
            hasFix = state.hasLocationFix,
            latitude = state.latitude,
            longitude = state.longitude,
            accuracyM = state.gpsAccuracyM
        )
        if (stateSnapshot.hasValidCoordinates) {
            return stateSnapshot
        }

        lastRecordedLocation?.let { loc ->
            val recordedSnapshot = SosLocationSnapshot(
                hasFix = true,
                latitude = loc.latitude,
                longitude = loc.longitude,
                accuracyM = if (loc.hasAccuracy()) loc.accuracy else 0f
            )
            if (recordedSnapshot.hasValidCoordinates) {
                return recordedSnapshot
            }
        }

        val hasLocationPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

        if (hasLocationPermission) {
            val freshLoc = withTimeoutOrNull(1_500L) {
                fetchLastKnownLocation()
            }
            if (freshLoc != null) {
                val freshSnapshot = SosLocationSnapshot(
                    hasFix = true,
                    latitude = freshLoc.latitude,
                    longitude = freshLoc.longitude,
                    accuracyM = if (freshLoc.hasAccuracy()) freshLoc.accuracy else 0f
                )
                if (freshSnapshot.hasValidCoordinates) {
                    app.rideRepository.updateState { current ->
                        current.copy(
                            latitude = freshLoc.latitude,
                            longitude = freshLoc.longitude,
                            hasLocationFix = true,
                            gpsAccuracyM = freshSnapshot.accuracyM
                        )
                    }
                    return freshSnapshot
                }
            }
        }

        return SosLocationSnapshot(hasFix = false, latitude = 0.0, longitude = 0.0)
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchLastKnownLocation(): Location? = suspendCancellableCoroutine { cont ->
        fusedClient.lastLocation
            .addOnSuccessListener { loc ->
                if (cont.isActive) cont.resume(loc)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(null)
            }
    }

    private suspend fun dispatchSos(peakG: Float, speedDropKmh: Float, isTestMode: Boolean) {
        val settings = app.preferencesRepository.settingsFlow.first()
        val contacts = settings.emergencyContacts
        val locationSnapshot = resolveCurrentLocationForSos()

        val outcome = if (isTestMode) "TEST_SIMULATED" else "SOS_DISPATCHED"
        app.tripRepository.logCrashEvent(
            peakGForce = peakG,
            speedDropKmh = speedDropKmh,
            outcome = outcome,
            isTestMode = isTestMode,
            lat = locationSnapshot.latitude,
            lng = locationSnapshot.longitude
        )

        val smsResult = sosSmsDispatcher.dispatchSosSms(
            contacts = contacts,
            location = locationSnapshot,
            peakG = peakG,
            speedDropKmh = speedDropKmh,
            isTestMode = isTestMode
        )

        var callStarted = false
        if (!isTestMode && contacts.isNotEmpty()) {
            val firstPhone = contacts.first().phone
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                val callIntent = Intent(Intent.ACTION_CALL).apply {
                    data = Uri.parse("tel:$firstPhone")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                callStarted = runCatching { startActivity(callIntent) }.isSuccess
            }
        }

        val callSuffix = if (callStarted && contacts.isNotEmpty()) {
            " Calling ${contacts.first().name}."
        } else {
            ""
        }

        val bannerText = when {
            isTestMode -> "SIMULATED SOS @ ${smsResult.coordTag} — Test Mode (no SMS/call sent)."
            smsResult.noContacts -> "SOS @ ${smsResult.coordTag} — add emergency contacts in Setup."
            smsResult.missingSmsPermission ->
                "SOS @ ${smsResult.coordTag} — grant SMS permission in Setup for auto-SMS.$callSuffix"
            smsResult.smsSentCount > 0 ->
                "SOS SMS sent (${smsResult.coordTag}) to ${smsResult.smsSentCount} contact(s).$callSuffix"
            else ->
                "SOS SMS delivery failed (${smsResult.coordTag}) — check signal.$callSuffix"
        }

        val resetCountdown = cachedCrashCountdownSec.coerceIn(10, 60)
        app.rideRepository.updateState {
            it.copy(
                isCrashAlertActive = false,
                crashCountdownSec = resetCountdown,
                crashTotalCountdownSec = resetCountdown,
                sosDispatchedBanner = bannerText
            )
        }
        app.voiceNavigator.speakPriority(bannerText)
    }

    private fun startAlarmEffects() {
        runCatching {
            toneGenerator?.release()
            toneGenerator = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            toneGenerator?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 900)
        }
    }

    private fun stopAlarmEffects() {
        runCatching {
            toneGenerator?.stopTone()
            toneGenerator?.release()
        }
        toneGenerator = null
    }

    private fun vibratePulse() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createOneShot(450L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
        runCatching {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 350)
        }
    }

    private fun postCrashCountdownNotification(secondsRemaining: Int, isTestMode: Boolean) {
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_CRASH_ALERT, true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val cancelIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, RideService::class.java).apply { action = ACTION_CANCEL_CRASH },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val sendNowIntent = PendingIntent.getService(
            this,
            12,
            Intent(this, RideService::class.java).apply { action = ACTION_SEND_SOS_NOW },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (isTestMode) "TEST CRASH ALERT • ${secondsRemaining}s" else "CRASH DETECTED • ${secondsRemaining}s"
        val notification = NotificationCompat.Builder(this, CHANNEL_CRASH_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText("Sending SOS SMS with GPS coordinates. Tap 'I'm OK' to cancel.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "I'm OK (Cancel)", cancelIntent)
            .addAction(0, "Send SOS Now", sendNowIntent)
            .build()

        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(CRASH_NOTIFICATION_ID, notification)
        }
    }

    private fun cancelCrashAlertNotification() {
        runCatching {
            getSystemService(NotificationManager::class.java)?.cancel(CRASH_NOTIFICATION_ID)
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "RideMode Active Ride",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent GPS tracking and crash detection while riding"
        }
        val crashChannel = NotificationChannel(
            CHANNEL_CRASH_ID,
            "Crash & Emergency SOS Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Urgent countdown alerts when a crash or manual SOS is triggered"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
        manager.createNotificationChannel(crashChannel)
    }

    private fun buildNotification(text: String, isAutoStarted: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, RideService::class.java).apply { action = ACTION_STOP_RIDE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val undoIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, RideService::class.java).apply { action = ACTION_UNDO_RIDE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("RideMode")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, if (isAutoStarted) "Stop" else "End Ride", stopIntent)

        if (isAutoStarted) {
            builder.addAction(0, "Undo", undoIntent)
        }
        return builder.build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (phase == RidePhase.RIDING) {
            serviceScope.launch { flushPendingPoints() }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        val remainingTripId = activeTripEntity?.id
        val remainingPoints = synchronized(pendingPoints) {
            if (pendingPoints.isEmpty()) emptyList()
            else pendingPoints.toList().also { pendingPoints.clear() }
        }
        val snapshotTrip = activeTripEntity
        if (remainingTripId != null && (remainingPoints.isNotEmpty() || snapshotTrip != null)) {
            app.appScope.launch(NonCancellable) {
                app.tripRepository.appendPointsBatch(remainingTripId, remainingPoints, snapshotTrip)
            }
        }
        releaseRideWakeLock()
        stopLocationUpdates()
        unregisterCrashAccelerometer()
        stopAlarmEffects()
        cancelCrashAlertNotification()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "ridemode_tracking"
        const val CHANNEL_CRASH_ID = "ridemode_crash_alert"
        const val NOTIFICATION_ID = 4101
        const val CRASH_NOTIFICATION_ID = 4102
        const val ACTION_START_RIDE = "com.example.ride.START_RIDE"
        const val ACTION_STOP_RIDE = "com.example.ride.STOP_RIDE"
        const val ACTION_UNDO_RIDE = "com.example.ride.UNDO_RIDE"
        const val ACTION_AUTO_PENDING = "com.example.ride.AUTO_PENDING"
        const val ACTION_AUTO_EXIT = "com.example.ride.AUTO_EXIT"
        const val ACTION_SIMULATE_CRASH = "com.example.ride.SIMULATE_CRASH"
        const val ACTION_MANUAL_SOS = "com.example.ride.MANUAL_SOS"
        const val ACTION_SEND_SOS_NOW = "com.example.ride.SEND_SOS_NOW"
        const val ACTION_CANCEL_CRASH = "com.example.ride.CANCEL_CRASH"
        const val EXTRA_CANCEL_BY_VOICE = "extra_cancel_by_voice"
        const val EXTRA_CRASH_ALERT = "extra_crash_alert"

        private const val CONFIRM_STREAK_MS = 20_000L
        private const val PENDING_TIMEOUT_MS = 120_000L
        private const val EXIT_STOP_MS = 120_000L
        private const val FLUSH_BATCH_THRESHOLD = 10
        private const val MAX_BUFFERED_POINTS = 2_000

        fun start(context: Context) = sendAction(context, ACTION_START_RIDE)
        fun stop(context: Context) = sendAction(context, ACTION_STOP_RIDE)

        fun sendAction(context: Context, action: String, byVoice: Boolean = false) {
            val intent = Intent(context, RideService::class.java).apply {
                this.action = action
                putExtra(EXTRA_CANCEL_BY_VOICE, byVoice)
            }
            if (action == ACTION_START_RIDE || action == ACTION_AUTO_PENDING) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
