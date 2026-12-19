package com.example.ride

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.example.data.EmergencyContact
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SosLocationSnapshot(
    val hasFix: Boolean,
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Float = 0f
) {
    val hasValidCoordinates: Boolean
        get() = hasFix &&
            !latitude.isNaN() &&
            !longitude.isNaN() &&
            !latitude.isInfinite() &&
            !longitude.isInfinite() &&
            !(latitude == 0.0 && longitude == 0.0)

    fun formatShortCoordTag(): String {
        return if (hasValidCoordinates) {
            String.format(Locale.US, "%.5f, %.5f", latitude, longitude)
        } else {
            "GPS pending"
        }
    }
}

data class SosDispatchResult(
    val smsSentCount: Int,
    val smsFailedCount: Int,
    val missingSmsPermission: Boolean,
    val noContacts: Boolean,
    val isTestMode: Boolean,
    val smsBody: String,
    val coordTag: String
)

/**
 * Formats and delivers emergency SOS SMS messages (including multipart SMS when needed)
 * containing exact GPS coordinates and a Google Maps link.
 */
class SosSmsDispatcher(
    private val context: Context,
    private val hasSmsPermissionCheck: (Context) -> Boolean = { ctx ->
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED
    },
    private val smsSender: ((phone: String, message: String) -> Unit)? = null
) {

    fun dispatchSosSms(
        contacts: List<EmergencyContact>,
        location: SosLocationSnapshot,
        peakG: Float,
        speedDropKmh: Float,
        isTestMode: Boolean,
        timestampMs: Long = System.currentTimeMillis()
    ): SosDispatchResult {
        val coordTag = location.formatShortCoordTag()
        val smsBody = buildSosSmsBody(
            location = location,
            peakG = peakG,
            speedDropKmh = speedDropKmh,
            timestampMs = timestampMs
        )

        if (isTestMode) {
            return SosDispatchResult(
                smsSentCount = 0,
                smsFailedCount = 0,
                missingSmsPermission = false,
                noContacts = contacts.isEmpty(),
                isTestMode = true,
                smsBody = smsBody,
                coordTag = coordTag
            )
        }

        if (contacts.isEmpty()) {
            return SosDispatchResult(
                smsSentCount = 0,
                smsFailedCount = 0,
                missingSmsPermission = false,
                noContacts = true,
                isTestMode = false,
                smsBody = smsBody,
                coordTag = coordTag
            )
        }

        if (!hasSmsPermissionCheck(context)) {
            return SosDispatchResult(
                smsSentCount = 0,
                smsFailedCount = contacts.size,
                missingSmsPermission = true,
                noContacts = false,
                isTestMode = false,
                smsBody = smsBody,
                coordTag = coordTag
            )
        }

        var sentCount = 0
        var failedCount = 0
        contacts.forEach { contact ->
            val phone = contact.phone.trim()
            if (phone.isEmpty()) {
                failedCount++
                return@forEach
            }
            val result = runCatching {
                val customSender = smsSender
                if (customSender != null) {
                    customSender(phone, smsBody)
                } else {
                    sendViaPlatformSmsManager(phone, smsBody)
                }
            }
            if (result.isSuccess) {
                sentCount++
            } else {
                failedCount++
            }
        }

        return SosDispatchResult(
            smsSentCount = sentCount,
            smsFailedCount = failedCount,
            missingSmsPermission = false,
            noContacts = false,
            isTestMode = false,
            smsBody = smsBody,
            coordTag = coordTag
        )
    }

    private fun sendViaPlatformSmsManager(phone: String, body: String) {
        val manager = resolveSmsManager(context)
            ?: throw IllegalStateException("SmsManager unavailable on this device")
        val parts = manager.divideMessage(body)
        if (parts != null && parts.size > 1) {
            manager.sendMultipartTextMessage(phone, null, parts, null, null)
        } else {
            manager.sendTextMessage(phone, null, body, null, null)
        }
    }

    companion object {
        fun buildSosSmsBody(
            location: SosLocationSnapshot,
            peakG: Float,
            speedDropKmh: Float,
            timestampMs: Long = System.currentTimeMillis()
        ): String {
            val timeStr = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(timestampMs))
            val triggerLine = if (peakG > 0f) {
                String.format(
                    Locale.US,
                    "Motorcycle crash detected (%.1fg impact, %.0f km/h drop) at %s.",
                    peakG,
                    speedDropKmh.coerceAtLeast(0f),
                    timeStr
                )
            } else {
                "Manual emergency SOS triggered by rider at $timeStr."
            }

            val locationBlock = if (location.hasValidCoordinates) {
                val accNote = if (location.accuracyM > 0f) {
                    String.format(Locale.US, " (+/-%.0fm)", location.accuracyM)
                } else {
                    ""
                }
                String.format(
                    Locale.US,
                    "GPS: %.6f, %.6f%s\nMap: https://maps.google.com/?q=%.6f,%.6f",
                    location.latitude,
                    location.longitude,
                    accNote,
                    location.latitude,
                    location.longitude
                )
            } else {
                "GPS: Location fix unavailable at alert time."
            }

            return "RIDEMODE EMERGENCY SOS\n$triggerLine\n$locationBlock"
        }

        private fun resolveSmsManager(context: Context): SmsManager? {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)?.let { return it }
            }
            @Suppress("DEPRECATION")
            return SmsManager.getDefault()
        }
    }
}
