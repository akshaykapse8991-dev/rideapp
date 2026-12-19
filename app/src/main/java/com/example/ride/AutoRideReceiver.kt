package com.example.ride

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity

/**
 * Receives Activity Recognition Transition events (`IN_VEHICLE` ENTER/EXIT) and forwards them
 * asynchronously to [RideService]. Android 12+ permits starting a foreground location service from
 * an ActivityRecognition Transition BroadcastReceiver exemption without launching an activity.
 */
class AutoRideReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        if (!ActivityTransitionResult.hasResult(intent)) return

        val result = ActivityTransitionResult.extractResult(intent) ?: return
        val events = result.transitionEvents
        if (events.isEmpty()) return

        for (event in events) {
            if (event.activityType != DetectedActivity.IN_VEHICLE) continue
            when (event.transitionType) {
                ActivityTransition.ACTIVITY_TRANSITION_ENTER -> {
                    val svcIntent = Intent(context, RideService::class.java).apply {
                        action = RideService.ACTION_AUTO_PENDING
                    }
                    runCatching { ContextCompat.startForegroundService(context, svcIntent) }
                }
                ActivityTransition.ACTIVITY_TRANSITION_EXIT -> {
                    val svcIntent = Intent(context, RideService::class.java).apply {
                        action = RideService.ACTION_AUTO_EXIT
                    }
                    runCatching { context.startService(svcIntent) }
                }
            }
        }
    }
}
