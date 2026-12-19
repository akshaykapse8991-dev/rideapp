package com.example.ride

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.DetectedActivity

/**
 * Registers Activity Recognition Transition updates (`IN_VEHICLE` ENTER and EXIT) so the app
 * performs zero continuous location polling while idle.
 *
 * Battery optimization guidance:
 * Guide riders to grant `Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` on the dashboard
 * prompt or Setup screen so manufacturer Doze policies do not delay transition deliveries or kill
 * the active GPS/crash-detection foreground service.
 */
class AutoRideManager(private val context: Context) {

    fun hasActivityRecognitionPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun register(onResult: ((Boolean) -> Unit)? = null) {
        if (!hasActivityRecognitionPermission()) {
            onResult?.invoke(false)
            return
        }
        val transitions = listOf(
            ActivityTransition.Builder()
                .setActivityType(DetectedActivity.IN_VEHICLE)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                .build(),
            ActivityTransition.Builder()
                .setActivityType(DetectedActivity.IN_VEHICLE)
                .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_EXIT)
                .build()
        )
        val request = ActivityTransitionRequest(transitions)
        runCatching {
            ActivityRecognition.getClient(context)
                .requestActivityTransitionUpdates(request, transitionPendingIntent())
                .addOnSuccessListener { onResult?.invoke(true) }
                .addOnFailureListener { onResult?.invoke(false) }
        }.onFailure {
            onResult?.invoke(false)
        }
    }

    @SuppressLint("MissingPermission")
    fun unregister() {
        runCatching {
            ActivityRecognition.getClient(context)
                .removeActivityTransitionUpdates(transitionPendingIntent())
        }
    }

    private fun transitionPendingIntent(): PendingIntent {
        val intent = Intent(context, AutoRideReceiver::class.java).apply {
            action = ACTION_ACTIVITY_TRANSITION
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }

    companion object {
        const val ACTION_ACTIVITY_TRANSITION = "com.example.ride.ACTION_ACTIVITY_TRANSITION"
        private const val REQUEST_CODE = 4201
    }
}
