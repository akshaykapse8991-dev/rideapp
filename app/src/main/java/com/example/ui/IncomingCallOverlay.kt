package com.example.ui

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
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.comms.IncomingCallUiState
import com.example.ui.theme.LocalRidePalette

@Composable
fun IncomingCallOverlay(
    callState: IncomingCallUiState,
    onAnswer: () -> Unit,
    onDecline: () -> Unit
) {
    val palette = LocalRidePalette.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.tarmac.copy(alpha = 0.97f))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(28.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "INCOMING CALL",
            style = MaterialTheme.typography.headlineLarge,
            color = palette.sodium
        )

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = callState.callerName.ifBlank { "Unknown Caller" },
                style = MaterialTheme.typography.displayMedium.copy(fontSize = 48.sp),
                color = palette.laneWhite,
                fontWeight = FontWeight.Bold
            )
            if (callState.callerNumber.isNotBlank() && callState.callerNumber != callState.callerName) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = callState.callerNumber,
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.dust
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Button(
                onClick = onDecline,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.brake,
                    contentColor = palette.laneWhite
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(128.dp)
                    .testTag("incoming_call_decline_button")
            ) {
                Icon(Icons.Default.CallEnd, contentDescription = "Decline call", modifier = Modifier.size(48.dp))
                Spacer(Modifier.width(14.dp))
                Text("DECLINE", style = MaterialTheme.typography.headlineLarge)
            }

            Button(
                onClick = onAnswer,
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.reflector,
                    contentColor = palette.tarmac
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(128.dp)
                    .testTag("incoming_call_answer_button")
            ) {
                Icon(Icons.Default.Call, contentDescription = "Answer call", modifier = Modifier.size(48.dp))
                Spacer(Modifier.width(14.dp))
                Text("ANSWER", style = MaterialTheme.typography.headlineLarge)
            }
        }
    }
}
