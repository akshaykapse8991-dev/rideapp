package com.example.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.core.content.ContextCompat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.BrightnessMode
import com.example.data.CrashSensitivity
import com.example.data.RideSettings
import com.example.data.SpeedUnit
import com.example.ui.theme.LocalRidePalette
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: RideSettings,
    isBatteryExempt: Boolean,
    handsFreeVoiceEnabled: Boolean,
    isAutoDark: Boolean,
    onSetUnit: (SpeedUnit) -> Unit,
    onSetKeepScreenOn: (Boolean) -> Unit,
    onSetBrightnessMode: (BrightnessMode) -> Unit,
    onSetAvoidTollsAndHighways: (Boolean) -> Unit,
    onSetAutoStartEnabled: (Boolean) -> Unit = {},
    onSetAutoStartSpeedKmh: (Int) -> Unit = {},
    onSetAutoStopMinutes: (Int) -> Unit = {},
    onSetSpeedAlertKmh: (Int) -> Unit = {},
    onRequestAutoRidePermissions: () -> Unit = {},
    onSetHandsFreeVoice: (Boolean) -> Unit,
    onSetCrashDetectionEnabled: (Boolean) -> Unit = {},
    onSetCrashCountdownSeconds: (Int) -> Unit = {},
    onSetCrashTestMode: (Boolean) -> Unit,
    onSetCrashSensitivity: (CrashSensitivity) -> Unit,
    onRequestSosPermissions: () -> Unit = {},
    onUpdateOdometer: (Double, Double, Boolean) -> Unit,
    onSimulateCrashTest: () -> Unit,
    onOpenEmergencyContacts: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalRidePalette.current
    val context = LocalContext.current

    var odomText by remember(settings.odometerKm) {
        mutableStateOf(String.format(Locale.US, "%.0f", settings.odometerKm))
    }
    var intervalText by remember(settings.serviceIntervalKm) {
        mutableStateOf(String.format(Locale.US, "%.0f", settings.serviceIntervalKm))
    }

    BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.tarmac)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onBack,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.kerb,
                    contentColor = palette.laneWhite
                ),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .height(88.dp)
                    .width(156.dp)
                    .testTag("settings_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(8.dp))
                Text("BACK", style = MaterialTheme.typography.headlineMedium)
            }
            Text("COCKPIT SETUP", style = MaterialTheme.typography.headlineLarge, color = palette.laneWhite)
            Spacer(Modifier.width(156.dp))
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Units & Brightness
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = palette.kerb,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("SPEED UNITS", style = MaterialTheme.typography.titleMedium, color = palette.dust)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                SpeedUnit.entries.forEach { unit ->
                                    val selected = settings.speedUnit == unit
                                    Button(
                                        onClick = { onSetUnit(unit) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (selected) palette.sodium else palette.kerbElevated,
                                            contentColor = if (selected) palette.tarmac else palette.laneWhite
                                        ),
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(88.dp)
                                            .testTag("unit_${unit.name.lowercase()}")
                                    ) {
                                        Text(unit.label, style = MaterialTheme.typography.headlineMedium)
                                    }
                                }
                            }
                        }
                    }

                    Surface(
                        color = palette.kerb,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            val modeSubtitle = if (settings.brightnessMode == BrightnessMode.AUTO) {
                                if (isAutoDark) "BRIGHTNESS • AUTO (NIGHT)" else "BRIGHTNESS • AUTO (DAY)"
                            } else {
                                "BRIGHTNESS MODE"
                            }
                            Text(modeSubtitle, style = MaterialTheme.typography.titleMedium, color = palette.dust)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                BrightnessMode.entries.forEach { mode ->
                                    val selected = settings.brightnessMode == mode
                                    Button(
                                        onClick = { onSetBrightnessMode(mode) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (selected) palette.sodium else palette.kerbElevated,
                                            contentColor = if (selected) palette.tarmac else palette.laneWhite
                                        ),
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(88.dp)
                                            .testTag("brightness_${mode.name.lowercase()}")
                                    ) {
                                        Text(mode.label, style = MaterialTheme.typography.titleLarge)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Screen & Bike-friendly Routing toggles
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SettingsToggleCard(
                        title = "KEEP SCREEN ON",
                        subtitle = "Prevents cockpit display sleep",
                        checked = settings.keepScreenOn,
                        onCheckedChange = onSetKeepScreenOn,
                        tag = "toggle_keep_screen_on",
                        modifier = Modifier.weight(1f)
                    )
                    SettingsToggleCard(
                        title = "BIKE-FRIENDLY ROUTES",
                        subtitle = "Avoid tolls and highways",
                        checked = settings.avoidTollsAndHighways,
                        onCheckedChange = onSetAvoidTollsAndHighways,
                        tag = "toggle_bike_routing",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Auto-Start & Auto-Stop Rides + Voice Speed Alert
            item {
                Surface(
                    color = palette.kerb,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("AUTOMATIC TRIP DETECTION & ALERTS", style = MaterialTheme.typography.titleLarge, color = palette.laneWhite)
                        SettingsToggleCard(
                            title = "AUTO-START RIDES",
                            subtitle = "Starts when moving > ${settings.autoStartSpeedKmh} km/h for 20s; stops after ${settings.autoStopMinutes} min idle",
                            checked = settings.autoStartEnabled,
                            onCheckedChange = onSetAutoStartEnabled,
                            tag = "toggle_auto_start_rides",
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GloveStepperCard(
                                label = "START SPEED",
                                valueText = "${settings.autoStartSpeedKmh} km/h",
                                onMinus = { onSetAutoStartSpeedKmh(settings.autoStartSpeedKmh - 5) },
                                onPlus = { onSetAutoStartSpeedKmh(settings.autoStartSpeedKmh + 5) },
                                modifier = Modifier.weight(1f)
                            )
                            GloveStepperCard(
                                label = "AUTO-STOP IDLE",
                                valueText = "${settings.autoStopMinutes} min",
                                onMinus = { onSetAutoStopMinutes(settings.autoStopMinutes - 1) },
                                onPlus = { onSetAutoStopMinutes(settings.autoStopMinutes + 1) },
                                modifier = Modifier.weight(1f)
                            )
                            GloveStepperCard(
                                label = "SPEED ALERT",
                                valueText = "${settings.speedAlertKmh} km/h",
                                onMinus = { onSetSpeedAlertKmh(settings.speedAlertKmh - 10) },
                                onPlus = { onSetSpeedAlertKmh(settings.speedAlertKmh + 10) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Button(
                            onClick = onRequestAutoRidePermissions,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.kerbElevated,
                                contentColor = palette.sodium
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(76.dp)
                                .testTag("auto_ride_permissions_button")
                        ) {
                            Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(26.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("GRANT BACKGROUND LOCATION & MOTION PERMISSIONS", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }

            // Hands-Free Voice Command Mode
            item {
                SettingsToggleCard(
                    title = "CONTINUOUS VOICE COMMANDS",
                    subtitle = "Auto-rearms SpeechRecognizer for hands-free Navigate, Music & SOS",
                    checked = handsFreeVoiceEnabled,
                    onCheckedChange = onSetHandsFreeVoice,
                    tag = "toggle_hands_free_voice",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Odometer & Service Reminder
            item {
                Surface(
                    color = palette.kerb,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("ODOMETER & SERVICE", style = MaterialTheme.typography.titleLarge, color = palette.laneWhite)
                            Text(
                                "Service due in ${settings.serviceDueInKm.toInt()} km",
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.sodium
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = odomText,
                                onValueChange = { odomText = it },
                                label = { Text("Odometer (km)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = intervalText,
                                onValueChange = { intervalText = it },
                                label = { Text("Interval (km)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val odom = odomText.toDoubleOrNull() ?: settings.odometerKm
                                    val interval = intervalText.toDoubleOrNull() ?: settings.serviceIntervalKm
                                    onUpdateOdometer(odom, interval, false)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.sodium,
                                    contentColor = palette.tarmac
                                ),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .height(88.dp)
                                    .testTag("save_odometer_button")
                            ) {
                                Text("SAVE", style = MaterialTheme.typography.titleLarge)
                            }
                            Button(
                                onClick = {
                                    val odom = odomText.toDoubleOrNull() ?: settings.odometerKm
                                    val interval = intervalText.toDoubleOrNull() ?: settings.serviceIntervalKm
                                    onUpdateOdometer(odom, interval, true)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.reflector,
                                    contentColor = palette.tarmac
                                ),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .height(88.dp)
                                    .testTag("mark_serviced_button")
                            ) {
                                Text("SERVICED", style = MaterialTheme.typography.titleLarge)
                            }
                        }
                    }
                }
            }

            // Crash Detection & Emergency Contacts
            item {
                val hasSmsPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.SEND_SMS
                ) == PackageManager.PERMISSION_GRANTED
                Surface(
                    color = palette.kerb,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("CRASH DETECTION & SOS", style = MaterialTheme.typography.titleLarge, color = palette.laneWhite)
                        SettingsToggleCard(
                            title = "ACCELEROMETER CRASH DETECTION",
                            subtitle = "Detects high-G impact + speed drop + stillness while riding",
                            checked = settings.crashDetectionEnabled,
                            onCheckedChange = onSetCrashDetectionEnabled,
                            tag = "toggle_crash_detection",
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CrashSensitivity.entries.forEach { level ->
                                val selected = settings.crashSensitivity == level
                                Button(
                                    onClick = { onSetCrashSensitivity(level) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (selected) palette.sodium else palette.kerbElevated,
                                        contentColor = if (selected) palette.tarmac else palette.laneWhite
                                    ),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(88.dp)
                                        .testTag("sensitivity_${level.name.lowercase()}")
                                ) {
                                    Text(level.label, style = MaterialTheme.typography.titleLarge)
                                }
                            }
                        }
                        Text("SOS COUNTDOWN TIMER", style = MaterialTheme.typography.labelLarge, color = palette.dust)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(15, 30, 45).forEach { seconds ->
                                val selected = settings.crashCountdownSeconds == seconds
                                Button(
                                    onClick = { onSetCrashCountdownSeconds(seconds) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (selected) palette.sodium else palette.kerbElevated,
                                        contentColor = if (selected) palette.tarmac else palette.laneWhite
                                    ),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(76.dp)
                                        .testTag("countdown_$seconds")
                                ) {
                                    Text("${seconds}s COUNTDOWN", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SettingsToggleCard(
                                title = "CRASH TEST MODE",
                                subtitle = "Simulates alert without real SMS/call",
                                checked = settings.crashTestMode,
                                onCheckedChange = onSetCrashTestMode,
                                tag = "toggle_crash_test_mode",
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = onSimulateCrashTest,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.brake,
                                    contentColor = palette.laneWhite
                                ),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(92.dp)
                                    .testTag("simulate_crash_button")
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(30.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("SIMULATE CRASH", style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        Button(
                            onClick = onOpenEmergencyContacts,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.kerbElevated,
                                contentColor = palette.laneWhite
                            ),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .testTag("open_emergency_contacts_button")
                        ) {
                            Icon(Icons.Default.Contacts, contentDescription = null, tint = palette.sodium, modifier = Modifier.size(30.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "EMERGENCY CONTACTS (${settings.emergencyContacts.size}/3) & CRASH LOGS",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        Button(
                            onClick = onRequestSosPermissions,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (hasSmsPerm) palette.kerbElevated else palette.brake.copy(alpha = 0.25f),
                                contentColor = if (hasSmsPerm) palette.reflector else palette.laneWhite
                            ),
                            border = BorderStroke(1.dp, if (hasSmsPerm) palette.reflector else palette.brake),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(76.dp)
                                .testTag("grant_sos_permissions_button")
                        ) {
                            Icon(Icons.Default.Sms, contentDescription = "SOS Permissions", modifier = Modifier.size(26.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = if (hasSmsPerm) "SOS SMS, CALL & VOICE PERMISSIONS READY" else "GRANT SOS SMS, CALL & MIC PERMISSIONS",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                    }
                }
            }

            // Battery optimization card
            item {
                Surface(
                    onClick = {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(intent) }
                    },
                    color = palette.kerb,
                    border = BorderStroke(1.dp, if (isBatteryExempt) palette.reflector else palette.sodium),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("BATTERY OPTIMIZATION", style = MaterialTheme.typography.titleLarge, color = palette.laneWhite)
                            Text(
                                "Exempt RideMode so GPS and crash monitoring never sleep.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.dust
                            )
                        }
                        Text(
                            text = if (isBatteryExempt) "EXEMPT" else "TAP TO ALLOW",
                            style = MaterialTheme.typography.titleLarge,
                            color = if (isBatteryExempt) palette.reflector else palette.sodium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GloveStepperCard(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current
    Surface(
        color = palette.kerbElevated,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = palette.dust)
            Text(valueText, style = MaterialTheme.typography.titleLarge, color = palette.sodium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onMinus,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.kerb, contentColor = palette.laneWhite),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(72.dp)
                ) { Icon(Icons.Default.Remove, contentDescription = "Decrease $label") }
                Button(
                    onClick = onPlus,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.kerb, contentColor = palette.laneWhite),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(72.dp)
                ) { Icon(Icons.Default.Add, contentDescription = "Increase $label") }
            }
        }
    }
}

@Composable
fun SettingsToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalRidePalette.current
    Surface(
        onClick = { onCheckedChange(!checked) },
        color = palette.kerb,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, if (checked) palette.sodium else palette.hairline),
        modifier = modifier
            .height(92.dp)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = palette.laneWhite)
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = palette.dust)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
