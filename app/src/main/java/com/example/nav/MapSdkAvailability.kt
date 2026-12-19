package com.example.nav

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.maps.MapsInitializer

/**
 * Guards Google Maps / Places / Routes / Roads SDK usage against missing, placeholder,
 * or non-string AndroidManifest meta-data values (for example numeric values like "1000"
 * compiled as integers by aapt2, which make Bundle.getString() return null and crash
 * MapsInitializer inside Compose composition).
 */
object MapSdkAvailability {

    private const val MANIFEST_MAPS_KEY = "com.google.android.geo.API_KEY"
    private const val CONNECTION_RESULT_SUCCESS = 0
    private const val MIN_API_KEY_LENGTH = 20

    fun isValidApiKey(rawKey: String?): Boolean {
        val trimmed = rawKey?.trim().orEmpty()
        if (trimmed.length < MIN_API_KEY_LENGTH) return false
        if (trimmed.startsWith("YOUR_", ignoreCase = true)) return false
        if (trimmed.equals("null", ignoreCase = true)) return false
        if (trimmed.equals("true", ignoreCase = true) || trimmed.equals("false", ignoreCase = true)) {
            return false
        }
        if (trimmed.all { it.isDigit() }) return false
        return true
    }

    fun readManifestMapsApiKey(context: Context): String? {
        return runCatching {
            val appInfo = context.packageManager.getApplicationInfo(
                context.packageName,
                PackageManager.GET_META_DATA
            )
            // Google Maps SDK specifically invokes Bundle.getString(), which returns null if
            // aapt2 compiled an unquoted integer literal (e.g. "1000") into manifest meta-data.
            appInfo.metaData?.getString(MANIFEST_MAPS_KEY)
        }.getOrNull()
    }

    fun hasValidManifestMapsKey(context: Context): Boolean {
        return isValidApiKey(readManifestMapsApiKey(context))
    }

    fun tryInitializeMapsSdk(context: Context): Boolean {
        if (!hasValidManifestMapsKey(context)) return false
        return runCatching {
            MapsInitializer.initialize(context.applicationContext) == CONNECTION_RESULT_SUCCESS
        }.getOrDefault(false)
    }
}

@Composable
fun rememberGoogleMapsSdkReady(): Boolean {
    val context = LocalContext.current
    val hasValidKey = remember(context) { MapSdkAvailability.hasValidManifestMapsKey(context) }
    if (!hasValidKey) return false

    val readyState = produceState(initialValue = false, key1 = context) {
        value = runCatching {
            MapSdkAvailability.tryInitializeMapsSdk(context)
        }.getOrDefault(false)
    }
    return readyState.value
}
