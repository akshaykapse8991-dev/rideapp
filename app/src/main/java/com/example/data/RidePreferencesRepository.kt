package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "ridemode_prefs")

enum class SpeedUnit(val label: String) {
    KMH("KM/H"),
    MPH("MPH")
}

enum class BrightnessMode(val label: String) {
    AUTO("AUTO"),
    NIGHT("NIGHT"),
    DAY("DAY")
}

enum class CrashSensitivity(val label: String, val gThreshold: Float) {
    LOW("LOW (5.0g)", 5.0f),
    MEDIUM("MED (4.0g)", 4.0f),
    HIGH("HIGH (3.2g)", 3.2f)
}

@Serializable
data class SavedPlace(
    val name: String,
    val address: String,
    val lat: Double,
    val lng: Double
)

@Serializable
data class EmergencyContact(
    val name: String,
    val phone: String
)

data class RideSettings(
    val speedUnit: SpeedUnit = SpeedUnit.KMH,
    val keepScreenOn: Boolean = true,
    val brightnessMode: BrightnessMode = BrightnessMode.AUTO,
    val avoidTollsAndHighways: Boolean = false,
    val homePlace: SavedPlace? = null,
    val workPlace: SavedPlace? = null,
    val readMessagesEnabled: Boolean = false,
    val privacySenderOnly: Boolean = true,
    val autoReplyMissedCalls: Boolean = false,
    val odometerKm: Double = 0.0,
    val serviceIntervalKm: Double = 5000.0,
    val lastServiceOdometerKm: Double = 0.0,
    val crashDetectionEnabled: Boolean = true,
    val crashCountdownSeconds: Int = 30,
    val crashTestMode: Boolean = false,
    val crashSensitivity: CrashSensitivity = CrashSensitivity.MEDIUM,
    val emergencyContacts: List<EmergencyContact> = emptyList(),
    val autoStartEnabled: Boolean = false,
    val autoStartSpeedKmh: Int = 15,
    val autoStopMinutes: Int = 5,
    val speedAlertKmh: Int = 110,
    val handsFreeVoiceEnabled: Boolean = false
) {
    val serviceDueInKm: Double
        get() = ((lastServiceOdometerKm + serviceIntervalKm) - odometerKm).coerceAtLeast(0.0)
}

class RidePreferencesRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val SPEED_UNIT = stringPreferencesKey("speed_unit")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val BRIGHTNESS_MODE = stringPreferencesKey("brightness_mode")
        val AVOID_TOLLS_HIGHWAYS = booleanPreferencesKey("avoid_tolls_highways")
        val HOME_PLACE = stringPreferencesKey("home_place")
        val WORK_PLACE = stringPreferencesKey("work_place")
        val READ_MESSAGES = booleanPreferencesKey("read_messages")
        val PRIVACY_SENDER_ONLY = booleanPreferencesKey("privacy_sender_only")
        val AUTO_REPLY_MISSED_CALLS = booleanPreferencesKey("auto_reply_missed_calls")
        val ODOMETER_KM = doublePreferencesKey("odometer_km")
        val SERVICE_INTERVAL_KM = doublePreferencesKey("service_interval_km")
        val LAST_SERVICE_ODOMETER_KM = doublePreferencesKey("last_service_odometer_km")
        val CRASH_DETECTION_ENABLED = booleanPreferencesKey("crash_detection_enabled")
        val CRASH_COUNTDOWN_SECONDS = intPreferencesKey("crash_countdown_seconds")
        val CRASH_TEST_MODE = booleanPreferencesKey("crash_test_mode")
        val CRASH_SENSITIVITY = stringPreferencesKey("crash_sensitivity")
        val EMERGENCY_CONTACTS = stringPreferencesKey("emergency_contacts")
        val AUTO_START_ENABLED = booleanPreferencesKey("auto_start_enabled")
        val AUTO_START_SPEED_KMH = intPreferencesKey("auto_start_speed_kmh")
        val AUTO_STOP_MINUTES = intPreferencesKey("auto_stop_minutes")
        val SPEED_ALERT_KMH = intPreferencesKey("speed_alert_kmh")
        val HANDS_FREE_VOICE_ENABLED = booleanPreferencesKey("hands_free_voice_enabled")
    }

    val settingsFlow: Flow<RideSettings> = context.dataStore.data.map { prefs ->
        val unit = prefs[Keys.SPEED_UNIT]?.let { runCatching { SpeedUnit.valueOf(it) }.getOrNull() } ?: SpeedUnit.KMH
        val brightness = prefs[Keys.BRIGHTNESS_MODE]?.let { runCatching { BrightnessMode.valueOf(it) }.getOrNull() } ?: BrightnessMode.AUTO
        val sensitivity = prefs[Keys.CRASH_SENSITIVITY]?.let { runCatching { CrashSensitivity.valueOf(it) }.getOrNull() } ?: CrashSensitivity.MEDIUM
        val home = prefs[Keys.HOME_PLACE]?.let { runCatching { json.decodeFromString<SavedPlace>(it) }.getOrNull() }
        val work = prefs[Keys.WORK_PLACE]?.let { runCatching { json.decodeFromString<SavedPlace>(it) }.getOrNull() }
        val contacts = prefs[Keys.EMERGENCY_CONTACTS]?.let {
            runCatching { json.decodeFromString<List<EmergencyContact>>(it) }.getOrNull()
        } ?: emptyList()

        RideSettings(
            speedUnit = unit,
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true,
            brightnessMode = brightness,
            avoidTollsAndHighways = prefs[Keys.AVOID_TOLLS_HIGHWAYS] ?: false,
            homePlace = home,
            workPlace = work,
            readMessagesEnabled = prefs[Keys.READ_MESSAGES] ?: false,
            privacySenderOnly = prefs[Keys.PRIVACY_SENDER_ONLY] ?: true,
            autoReplyMissedCalls = prefs[Keys.AUTO_REPLY_MISSED_CALLS] ?: false,
            odometerKm = prefs[Keys.ODOMETER_KM] ?: 0.0,
            serviceIntervalKm = prefs[Keys.SERVICE_INTERVAL_KM] ?: 5000.0,
            lastServiceOdometerKm = prefs[Keys.LAST_SERVICE_ODOMETER_KM] ?: 0.0,
            crashDetectionEnabled = prefs[Keys.CRASH_DETECTION_ENABLED] ?: true,
            crashCountdownSeconds = (prefs[Keys.CRASH_COUNTDOWN_SECONDS] ?: 30).coerceIn(10, 60),
            crashTestMode = prefs[Keys.CRASH_TEST_MODE] ?: false,
            crashSensitivity = sensitivity,
            emergencyContacts = contacts,
            autoStartEnabled = prefs[Keys.AUTO_START_ENABLED] ?: false,
            autoStartSpeedKmh = prefs[Keys.AUTO_START_SPEED_KMH] ?: 15,
            autoStopMinutes = prefs[Keys.AUTO_STOP_MINUTES] ?: 5,
            speedAlertKmh = prefs[Keys.SPEED_ALERT_KMH] ?: 110,
            handsFreeVoiceEnabled = prefs[Keys.HANDS_FREE_VOICE_ENABLED] ?: false
        )
    }

    suspend fun setSpeedUnit(unit: SpeedUnit) {
        context.dataStore.edit { it[Keys.SPEED_UNIT] = unit.name }
    }

    suspend fun setKeepScreenOn(enabled: Boolean) {
        context.dataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    }

    suspend fun setBrightnessMode(mode: BrightnessMode) {
        context.dataStore.edit { it[Keys.BRIGHTNESS_MODE] = mode.name }
    }

    suspend fun setAvoidTollsAndHighways(avoid: Boolean) {
        context.dataStore.edit { it[Keys.AVOID_TOLLS_HIGHWAYS] = avoid }
    }

    suspend fun setHomePlace(place: SavedPlace) {
        context.dataStore.edit { it[Keys.HOME_PLACE] = json.encodeToString(place) }
    }

    suspend fun setWorkPlace(place: SavedPlace) {
        context.dataStore.edit { it[Keys.WORK_PLACE] = json.encodeToString(place) }
    }

    suspend fun setReadMessagesEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.READ_MESSAGES] = enabled }
    }

    suspend fun setPrivacySenderOnly(senderOnly: Boolean) {
        context.dataStore.edit { it[Keys.PRIVACY_SENDER_ONLY] = senderOnly }
    }

    suspend fun setAutoReplyMissedCalls(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_REPLY_MISSED_CALLS] = enabled }
    }

    suspend fun updateOdometerAndService(odometerKm: Double, intervalKm: Double, resetLastService: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ODOMETER_KM] = odometerKm.coerceAtLeast(0.0)
            prefs[Keys.SERVICE_INTERVAL_KM] = intervalKm.coerceAtLeast(100.0)
            if (resetLastService) {
                prefs[Keys.LAST_SERVICE_ODOMETER_KM] = odometerKm.coerceAtLeast(0.0)
            }
        }
    }

    suspend fun addTripDistanceToOdometer(distanceKm: Double) {
        if (distanceKm <= 0.0) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.ODOMETER_KM] ?: 0.0
            prefs[Keys.ODOMETER_KM] = current + distanceKm
        }
    }

    suspend fun setCrashDetectionEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CRASH_DETECTION_ENABLED] = enabled }
    }

    suspend fun setCrashCountdownSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.CRASH_COUNTDOWN_SECONDS] = seconds.coerceIn(10, 60) }
    }

    suspend fun setCrashTestMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CRASH_TEST_MODE] = enabled }
    }

    suspend fun setCrashSensitivity(sensitivity: CrashSensitivity) {
        context.dataStore.edit { it[Keys.CRASH_SENSITIVITY] = sensitivity.name }
    }

    suspend fun setAutoStartEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_START_ENABLED] = enabled }
    }

    suspend fun setAutoStartSpeedKmh(speedKmh: Int) {
        context.dataStore.edit { it[Keys.AUTO_START_SPEED_KMH] = speedKmh.coerceIn(5, 60) }
    }

    suspend fun setAutoStopMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.AUTO_STOP_MINUTES] = minutes.coerceIn(2, 30) }
    }

    suspend fun setSpeedAlertKmh(speedKmh: Int) {
        context.dataStore.edit { it[Keys.SPEED_ALERT_KMH] = speedKmh.coerceIn(40, 220) }
    }

    suspend fun setHandsFreeVoiceEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HANDS_FREE_VOICE_ENABLED] = enabled }
    }

    suspend fun addEmergencyContact(contact: EmergencyContact) {
        context.dataStore.edit { prefs ->
            val existing = prefs[Keys.EMERGENCY_CONTACTS]?.let {
                runCatching { json.decodeFromString<List<EmergencyContact>>(it) }.getOrNull()
            } ?: emptyList()
            val updated = (existing.filterNot { it.phone == contact.phone } + contact).take(3)
            prefs[Keys.EMERGENCY_CONTACTS] = json.encodeToString(updated)
        }
    }

    suspend fun removeEmergencyContact(phone: String) {
        context.dataStore.edit { prefs ->
            val existing = prefs[Keys.EMERGENCY_CONTACTS]?.let {
                runCatching { json.decodeFromString<List<EmergencyContact>>(it) }.getOrNull()
            } ?: emptyList()
            prefs[Keys.EMERGENCY_CONTACTS] = json.encodeToString(existing.filterNot { it.phone == phone })
        }
    }
}
