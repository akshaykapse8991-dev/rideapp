package com.example.ride

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.RideModeApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as? RideModeApp ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = app.preferencesRepository.settingsFlow.first()
                if (settings.autoStartEnabled) {
                    app.autoRideManager.register()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
