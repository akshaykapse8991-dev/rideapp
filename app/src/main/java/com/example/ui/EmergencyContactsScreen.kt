package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.EmergencyContact
import com.example.data.db.CrashLogEntity
import com.example.ui.theme.LocalRidePalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun EmergencyContactsScreen(
    contacts: List<EmergencyContact>,
    crashLogs: List<CrashLogEntity>,
    onAddContact: (EmergencyContact) -> Unit,
    onRemoveContact: (String) -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalRidePalette.current
    val context = LocalContext.current

    var showManualDialog by remember { mutableStateOf(false) }
    var manualName by remember { mutableStateOf("") }
    var manualPhone by remember { mutableStateOf("") }
    var hasSmsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    BackHandler(enabled = !showManualDialog, onBack = onBack)

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasSmsPermission = granted
    }

    // Uses Phone.CONTENT_URI picker so Android grants temporary per-item URI read access without READ_CONTACTS
    val contactPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data ?: return@rememberLauncherForActivityResult
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            runCatching {
                context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val name = cursor.getString(0) ?: "Emergency Contact"
                        val phone = cursor.getString(1)?.trim().orEmpty()
                        if (phone.isNotBlank()) {
                            onAddContact(EmergencyContact(name = name, phone = phone))
                        }
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.tarmac)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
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
                        .height(84.dp)
                        .width(148.dp)
                        .testTag("emergency_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    Spacer(Modifier.width(8.dp))
                    Text("BACK", style = MaterialTheme.typography.headlineMedium)
                }

                Text(
                    text = "EMERGENCY SOS (${contacts.size}/3)",
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.laneWhite
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { showManualDialog = true },
                        enabled = contacts.size < 3,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.kerbElevated,
                            contentColor = palette.laneWhite
                        ),
                        border = BorderStroke(1.dp, palette.sodium),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .height(84.dp)
                            .testTag("manual_emergency_contact_button")
                    ) {
                        Icon(Icons.Default.Dialpad, contentDescription = "Type Phone Number")
                        Spacer(Modifier.width(8.dp))
                        Text("TYPE", style = MaterialTheme.typography.titleLarge)
                    }

                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
                            runCatching { contactPickerLauncher.launch(intent) }
                        },
                        enabled = contacts.size < 3,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.sodium,
                            contentColor = palette.tarmac
                        ),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .height(84.dp)
                            .testTag("add_emergency_contact_button")
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = "Pick Contact")
                        Spacer(Modifier.width(8.dp))
                        Text("PICK", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }

            if (!hasSmsPermission) {
                Surface(
                    color = palette.brake.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, palette.brake),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Sms, contentDescription = "SMS Permission Required", tint = palette.brake)
                            Text(
                                text = "Grant SMS permission so RideMode can text GPS coordinates automatically.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.laneWhite
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = { smsPermissionLauncher.launch(Manifest.permission.SEND_SMS) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.brake,
                                contentColor = palette.laneWhite
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(64.dp)
                                .testTag("grant_sos_sms_button")
                        ) {
                            Text("ALLOW SMS", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // LEFT: Saved emergency contacts (up to 3)
                Column(
                    modifier = Modifier
                        .weight(0.5f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("SOS RECIPIENTS", style = MaterialTheme.typography.labelLarge, color = palette.sodium)
                    if (contacts.isEmpty()) {
                        Surface(
                            color = palette.kerb,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text("No Contacts Added", style = MaterialTheme.typography.titleLarge, color = palette.laneWhite)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Type or pick up to 3 contacts. All receive an SOS SMS with GPS coordinates; the first is called automatically if not cancelled.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = palette.dust
                                )
                            }
                        }
                    } else {
                        contacts.forEachIndexed { idx, contact ->
                            Surface(
                                color = palette.kerb,
                                border = BorderStroke(1.dp, if (idx == 0) palette.brake else palette.hairline),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(92.dp)
                                    .testTag("emergency_contact_card_$idx")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (idx == 0) "${contact.name} (SMS + CALL)" else "${contact.name} (SMS)",
                                            style = MaterialTheme.typography.titleLarge,
                                            color = palette.laneWhite
                                        )
                                        Text(contact.phone, style = MaterialTheme.typography.labelLarge, color = palette.dust)
                                    }
                                    Button(
                                        onClick = { onRemoveContact(contact.phone) },
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.brake),
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .height(76.dp)
                                            .width(92.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Remove ${contact.name}")
                                    }
                                }
                            }
                        }
                    }
                }

                // RIGHT: Room Crash Log viewer for false-positive tuning
                Surface(
                    color = palette.kerb,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .weight(0.5f)
                        .fillMaxHeight()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("CRASH & SOS EVENT LOG (ROOM)", style = MaterialTheme.typography.labelLarge, color = palette.sodium)
                        if (crashLogs.isEmpty()) {
                            Text(
                                "Every crash trigger, test simulation, and cancellation is logged here with GPS coordinates.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.dust
                            )
                        } else {
                            val fmt = SimpleDateFormat("MMM dd HH:mm", Locale.US)
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(crashLogs, key = { it.id }) { log ->
                                    Surface(
                                        color = palette.kerbElevated,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(log.outcome, style = MaterialTheme.typography.titleMedium, color = palette.laneWhite)
                                                Text(fmt.format(Date(log.timestamp)), style = MaterialTheme.typography.labelMedium, color = palette.dust)
                                            }
                                            val hasCoords = log.lat != 0.0 || log.lng != 0.0
                                            val coordInfo = if (hasCoords) {
                                                String.format(Locale.US, " • %.4f, %.4f", log.lat, log.lng)
                                            } else {
                                                ""
                                            }
                                            Text(
                                                text = String.format(
                                                    Locale.US,
                                                    "Peak: %.1fg • Drop: %.0f km/h • Test: %s%s",
                                                    log.peakGForce,
                                                    log.speedDropKmh,
                                                    if (log.isTestMode) "YES" else "NO",
                                                    coordInfo
                                                ),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = palette.sodium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showManualDialog) {
            BackHandler { showManualDialog = false }
            val cleanedDigits = manualPhone.filter { it.isDigit() }
            val isPhoneValid = cleanedDigits.length >= 3
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.tarmac.copy(alpha = 0.82f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { showManualDialog = false }
                        )
                )
                Surface(
                    color = palette.kerb,
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.5.dp, palette.sodium),
                    modifier = Modifier
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(16.dp)
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "ADD EMERGENCY CONTACT",
                            style = MaterialTheme.typography.headlineMedium,
                            color = palette.laneWhite
                        )
                        Text(
                            text = "Enter a contact number to receive automatic SOS SMS alerts with your GPS location.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.dust
                        )
                        OutlinedTextField(
                            value = manualName,
                            onValueChange = { manualName = it },
                            label = { Text("Contact Name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_contact_name_input")
                        )
                        OutlinedTextField(
                            value = manualPhone,
                            onValueChange = { manualPhone = it },
                            label = { Text("Phone Number (e.g. +15551234567)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("manual_contact_phone_input")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showManualDialog = false },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(64.dp)
                            ) {
                                Text("CANCEL", style = MaterialTheme.typography.titleMedium, color = palette.dust)
                            }
                            Button(
                                onClick = {
                                    val safeName = manualName.trim().ifEmpty { "Emergency Contact" }
                                    val safePhone = manualPhone.trim()
                                    if (isPhoneValid) {
                                        onAddContact(EmergencyContact(name = safeName, phone = safePhone))
                                        manualName = ""
                                        manualPhone = ""
                                        showManualDialog = false
                                    }
                                },
                                enabled = isPhoneValid,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.reflector,
                                    contentColor = palette.tarmac
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1.4f)
                                    .height(64.dp)
                                    .testTag("manual_contact_save_button")
                            ) {
                                Text("SAVE CONTACT", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
