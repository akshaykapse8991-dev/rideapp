package com.example.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.comms.CommsLogEntry
import com.example.comms.MessageVoiceState
import com.example.data.RideSettings
import com.example.ui.theme.LocalRidePalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CallsMessagesScreen(
    settings: RideSettings,
    notificationAccessEnabled: Boolean,
    voiceState: MessageVoiceState,
    logs: List<CommsLogEntry>,
    onSetReadMessages: (Boolean) -> Unit,
    onSetPrivacySenderOnly: (Boolean) -> Unit,
    onSetAutoReplyMissedCalls: (Boolean) -> Unit,
    onRefreshStatuses: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalRidePalette.current
    val context = LocalContext.current

    BackHandler(onBack = onBack)

    LaunchedEffect(Unit) {
        onRefreshStatuses()
    }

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
                    .testTag("calls_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                Spacer(Modifier.width(8.dp))
                Text("BACK", style = MaterialTheme.typography.headlineMedium)
            }
            Text("CALLS & MESSAGES", style = MaterialTheme.typography.headlineLarge, color = palette.laneWhite)
            Spacer(Modifier.width(72.dp))
        }

        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(0.55f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Notification Access guide
                Surface(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                    },
                    color = palette.kerb,
                    border = BorderStroke(
                        1.dp,
                        if (notificationAccessEnabled) palette.reflector else palette.sodium
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                        .testTag("notification_access_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                Icons.Default.NotificationsActive,
                                contentDescription = "Notification Access",
                                tint = if (notificationAccessEnabled) palette.reflector else palette.sodium
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("NOTIFICATION ACCESS", style = MaterialTheme.typography.titleMedium, color = palette.laneWhite)
                                Text(
                                    "Required to read WhatsApp & SMS aloud",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.dust
                                )
                            }
                        }
                        Text(
                            text = if (notificationAccessEnabled) "ENABLED" else "GRANT",
                            style = MaterialTheme.typography.titleLarge,
                            color = if (notificationAccessEnabled) palette.reflector else palette.sodium
                        )
                    }
                }

                SettingsToggleCard(
                    title = "READ MESSAGES ALOUD",
                    subtitle = "Announces incoming WhatsApp & SMS on headset",
                    checked = settings.readMessagesEnabled,
                    onCheckedChange = onSetReadMessages,
                    tag = "toggle_read_messages",
                    modifier = Modifier.fillMaxWidth()
                )

                SettingsToggleCard(
                    title = "PRIVACY: SENDER ONLY",
                    subtitle = "Reads caller/sender name without message body",
                    checked = settings.privacySenderOnly,
                    onCheckedChange = onSetPrivacySenderOnly,
                    tag = "toggle_privacy_sender_only",
                    modifier = Modifier.fillMaxWidth()
                )

                SettingsToggleCard(
                    title = "AUTO-REPLY MISSED CALLS",
                    subtitle = "Sends \"I'm riding, will call back\" (15-min limit)",
                    checked = settings.autoReplyMissedCalls,
                    onCheckedChange = onSetAutoReplyMissedCalls,
                    tag = "toggle_auto_reply",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // RIGHT: Live Voice Reply status & Comms Activity Log
            Surface(
                color = palette.kerb,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("VOICE ASSISTANT STATUS", style = MaterialTheme.typography.labelLarge, color = palette.sodium)
                    Text(voiceState.statusText, style = MaterialTheme.typography.titleLarge, color = palette.laneWhite)

                    Spacer(Modifier.height(6.dp))
                    Text("RECENT ACTIVITY", style = MaterialTheme.typography.labelLarge, color = palette.dust)
                    if (logs.isEmpty()) {
                        Text(
                            "Calls, message read-alouds, and auto-replies during rides appear here.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = palette.dust
                        )
                    } else {
                        val fmt = SimpleDateFormat("HH:mm", Locale.US)
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(logs) { entry ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(fmt.format(Date(entry.timestamp)), style = MaterialTheme.typography.labelMedium, color = palette.sodium)
                                    Text(entry.summary, style = MaterialTheme.typography.bodyLarge, color = palette.laneWhite)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
