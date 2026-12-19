package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.ui.theme.LocalRidePalette

data class PermissionStepItem(
    val permission: String,
    val title: String,
    val explanation: String,
    val icon: ImageVector,
    val requiresSettingsRedirectOnAndroid11Plus: Boolean = false
)

fun missingPermissionsForScope(context: Context, scope: FeaturePermissionScope): List<PermissionStepItem> {
    val list = mutableListOf<PermissionStepItem>()

    fun addIfMissing(
        perm: String,
        title: String,
        explanation: String,
        icon: ImageVector,
        requiresSettingsRedirectOnAndroid11Plus: Boolean = false
    ) {
        if (ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED) {
            list.add(
                PermissionStepItem(
                    permission = perm,
                    title = title,
                    explanation = explanation,
                    icon = icon,
                    requiresSettingsRedirectOnAndroid11Plus = requiresSettingsRedirectOnAndroid11Plus
                )
            )
        }
    }

    when (scope) {
        FeaturePermissionScope.RIDE_TRACKING -> {
            addIfMissing(
                Manifest.permission.ACCESS_FINE_LOCATION,
                "Location",
                "Needed to track your live speed, route, and crash coordinates.",
                Icons.Default.LocationOn
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                addIfMissing(
                    Manifest.permission.POST_NOTIFICATIONS,
                    "Notifications",
                    "Keeps the active ride tracking indicator visible on your lock screen.",
                    Icons.Default.Notifications
                )
            }
            addIfMissing(
                Manifest.permission.SEND_SMS,
                "Emergency SOS SMS",
                "Automatically texts your GPS coordinates to saved contacts if a crash is detected.",
                Icons.Default.Sms
            )
        }
        FeaturePermissionScope.AUTO_RIDE -> {
            // Android 10+ requires foreground location BEFORE background location (two-step rule)
            addIfMissing(
                Manifest.permission.ACCESS_FINE_LOCATION,
                "Location",
                "Step 1: Allows GPS speed verification when your motorcycle starts moving.",
                Icons.Default.LocationOn
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                addIfMissing(
                    Manifest.permission.ACTIVITY_RECOGNITION,
                    "Motion Detection",
                    "Detects riding motion without draining battery polling GPS while parked.",
                    Icons.AutoMirrored.Filled.DirectionsBike
                )
                addIfMissing(
                    Manifest.permission.ACCESS_BACKGROUND_LOCATION,
                    "Background Location",
                    "Step 2: Choose 'Allow all the time' so auto-started rides track with the screen off.",
                    Icons.Default.LocationOn,
                    requiresSettingsRedirectOnAndroid11Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                addIfMissing(
                    Manifest.permission.POST_NOTIFICATIONS,
                    "Notifications",
                    "Shows the 'Ride started automatically' Stop & Undo controls.",
                    Icons.Default.Notifications
                )
            }
        }
        FeaturePermissionScope.MAPS -> {
            addIfMissing(
                Manifest.permission.ACCESS_FINE_LOCATION,
                "Location",
                "Centers the map on your bike and announces turns accurately.",
                Icons.Default.LocationOn
            )
        }
        FeaturePermissionScope.MUSIC -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                addIfMissing(
                    Manifest.permission.READ_MEDIA_AUDIO,
                    "Audio Library",
                    "Finds local songs and albums stored on your phone.",
                    Icons.Default.MusicNote
                )
            } else {
                addIfMissing(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    "Audio Library",
                    "Finds local songs and albums stored on your phone.",
                    Icons.Default.MusicNote
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                addIfMissing(
                    Manifest.permission.BLUETOOTH_CONNECT,
                    "Bluetooth",
                    "Connects helmet headset media buttons to RideMode playback.",
                    Icons.Default.Bluetooth
                )
            }
        }
        FeaturePermissionScope.CALLS -> {
            addIfMissing(
                Manifest.permission.READ_PHONE_STATE,
                "Phone",
                "Detects incoming calls so RideMode can show huge Answer/Decline buttons.",
                Icons.Default.Phone
            )
            addIfMissing(
                Manifest.permission.ANSWER_PHONE_CALLS,
                "Answer Calls",
                "Lets you answer or decline calls with one gloved tap.",
                Icons.Default.Phone
            )
            addIfMissing(
                Manifest.permission.RECORD_AUDIO,
                "Microphone",
                "Captures your voice reply to incoming WhatsApp and SMS messages.",
                Icons.Default.Mic
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                addIfMissing(
                    Manifest.permission.BLUETOOTH_CONNECT,
                    "Bluetooth",
                    "Routes voice announcements directly to your helmet headset.",
                    Icons.Default.Bluetooth
                )
            }
            addIfMissing(
                Manifest.permission.SEND_SMS,
                "SMS Auto-Reply",
                "Sends 'I'm riding, will call back' when you miss a call.",
                Icons.Default.Sms
            )
        }
        FeaturePermissionScope.SOS -> {
            addIfMissing(
                Manifest.permission.SEND_SMS,
                "SMS SOS",
                "Texts your live GPS link to emergency contacts after a crash.",
                Icons.Default.Sms
            )
            addIfMissing(
                Manifest.permission.CALL_PHONE,
                "Emergency Call",
                "Automatically dials your primary emergency contact if you don't cancel.",
                Icons.Default.Phone
            )
            addIfMissing(
                Manifest.permission.RECORD_AUDIO,
                "Microphone",
                "Lets you cancel a crash alert hands-free by saying 'I'm OK'.",
                Icons.Default.Mic
            )
        }
        FeaturePermissionScope.VOICE_COMMAND -> {
            addIfMissing(
                Manifest.permission.RECORD_AUDIO,
                "Microphone",
                "Lets you trigger Navigation, Music, and SOS with voice commands while riding.",
                Icons.Default.Mic
            )
        }
    }
    return list
}

@Composable
fun PermissionFlowScreen(
    scope: FeaturePermissionScope,
    onFinished: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalRidePalette.current
    val context = LocalContext.current
    val steps = remember(scope) { missingPermissionsForScope(context, scope) }
    var index by remember { mutableIntStateOf(0) }
    var finishedDispatched by remember { mutableStateOf(false) }

    val dispatchFinished: () -> Unit = {
        if (!finishedDispatched) {
            finishedDispatched = true
            onFinished()
        }
    }

    BackHandler(onBack = onBack)

    LaunchedEffect(index, steps.size) {
        if (index >= steps.size) {
            dispatchFinished()
        }
    }

    if (index >= steps.size) {
        return
    }

    val current = steps[index]
    val advance: () -> Unit = {
        if (index + 1 < steps.size) {
            index++
        } else {
            dispatchFinished()
        }
    }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        advance()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.tarmac)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        verticalArrangement = Arrangement.SpaceBetween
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
                    .testTag("permission_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                Spacer(Modifier.width(10.dp))
                Text("BACK", style = MaterialTheme.typography.titleLarge)
            }

            Text(
                text = "PERMISSION ${index + 1} OF ${steps.size}",
                style = MaterialTheme.typography.labelLarge,
                color = palette.sodium
            )
        }

        Surface(
            color = palette.kerb,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Surface(
                    color = palette.sodium.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.size(88.dp)
                ) {
                    Icon(
                        imageVector = current.icon,
                        contentDescription = current.title,
                        tint = palette.sodium,
                        modifier = Modifier
                            .padding(20.dp)
                            .fillMaxSize()
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = current.title.uppercase(),
                        style = MaterialTheme.typography.headlineLarge,
                        color = palette.laneWhite,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = current.explanation,
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.dust,
                        fontSize = 20.sp
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            OutlinedButton(
                onClick = advance,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(96.dp)
                    .testTag("permission_skip_button")
            ) {
                Text("SKIP", style = MaterialTheme.typography.headlineMedium, color = palette.dust)
            }

            Button(
                onClick = {
                    if (current.requiresSettingsRedirectOnAndroid11Plus) {
                        val hasFg = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasFg) {
                            launcher.launch(current.permission)
                        } else {
                            val appSettings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            runCatching { context.startActivity(appSettings) }
                            advance()
                        }
                    } else {
                        launcher.launch(current.permission)
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.reflector,
                    contentColor = palette.tarmac
                ),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .weight(2f)
                    .height(96.dp)
                    .testTag("permission_allow_button")
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
                Text("ALLOW ${current.title.uppercase()}", style = MaterialTheme.typography.headlineMedium)
            }
        }
    }
}
