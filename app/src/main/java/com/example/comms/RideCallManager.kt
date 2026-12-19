package com.example.comms

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.SmsManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.example.data.RidePreferencesRepository
import com.example.nav.VoiceNavigator
import com.example.ride.RideRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

data class IncomingCallUiState(
    val isRinging: Boolean = false,
    val callerName: String = "",
    val callerNumber: String = ""
)

data class CommsLogEntry(
    val timestamp: Long,
    val summary: String
)

/**
 * Hands-free Call Monitor & Auto-Reply Manager.
 *
 * Architecture trade-offs (CallScreeningService / InCallService vs TelephonyCallback):
 * - InCallService provides full call audio/UI replacement, BUT Android restricts binding it
 *   exclusively to the user's single default Phone/Dialer app (ROLE_DIALER), which most riders
 *   do not want to replace permanently.
 * - CallScreeningService (API 24+) receives incoming call numbers cleanly when granted the
 *   Call Screening role, without replacing the dialer, and works even when READ_CALL_LOG is
 *   avoided.
 * - TelephonyCallback (API 31+) / PhoneStateListener (API 26-30) tracks RINGING -> OFFHOOK -> IDLE
 *   transitions reliably with READ_PHONE_STATE, and TelecomManager.acceptRingingCall() / endCall()
 *   (API 28+) answers or declines calls from our giant glove-friendly overlay.
 */
class RideCallManager(
    private val context: Context,
    private val rideRepository: RideRepository,
    private val prefsRepository: RidePreferencesRepository,
    private val voiceNavigator: VoiceNavigator
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
    private val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager

    private val _incomingCall = MutableStateFlow(IncomingCallUiState())
    val incomingCall: StateFlow<IncomingCallUiState> = _incomingCall.asStateFlow()

    private val _logs = MutableStateFlow<List<CommsLogEntry>>(emptyList())
    val logs: StateFlow<List<CommsLogEntry>> = _logs.asStateFlow()

    private val lastAutoReplySentMs = ConcurrentHashMap<String, Long>()
    private var lastCallState = TelephonyManager.CALL_STATE_IDLE
    private var lastCallerNumber = ""
    private var lastCallerName = ""
    private var wasAnswered = false
    private var isRegistered = false

    fun registerIfPermitted() {
        if (isRegistered) return
        val hasPhoneState = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneState) return

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                registerTelephonyCallbackApi31()
            } else {
                registerLegacyPhoneStateListener()
            }
            isRegistered = true
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun registerTelephonyCallbackApi31() {
        telephonyManager.registerTelephonyCallback(
            ContextCompat.getMainExecutor(context),
            object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) {
                    handleCallStateChange(state, null)
                }
            }
        )
    }

    @Suppress("DEPRECATION")
    private fun registerLegacyPhoneStateListener() {
        telephonyManager.listen(
            object : PhoneStateListener() {
                @Deprecated("Deprecated in Java")
                override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                    handleCallStateChange(state, phoneNumber)
                }
            },
            PhoneStateListener.LISTEN_CALL_STATE
        )
    }

    fun onCallScreened(callerNumber: String, callerDisplayName: String?) {
        val number = callerNumber.trim()
        val display = callerDisplayName?.takeIf { it.isNotBlank() } ?: number.ifBlank { "Unknown Caller" }
        lastCallerNumber = number
        lastCallerName = display
        if (_incomingCall.value.isRinging) {
            _incomingCall.update { it.copy(callerName = display, callerNumber = number) }
        }
    }

    private fun handleCallStateChange(state: Int, incomingNumber: String?) {
        if (!incomingNumber.isNullOrBlank()) {
            lastCallerNumber = incomingNumber
            if (lastCallerName.isBlank()) lastCallerName = incomingNumber
        }

        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                wasAnswered = false
                val display = lastCallerName.ifBlank { lastCallerNumber.ifBlank { "Incoming Caller" } }
                _incomingCall.value = IncomingCallUiState(
                    isRinging = true,
                    callerName = display,
                    callerNumber = lastCallerNumber
                )
                voiceNavigator.speakPriority("Incoming call from $display.")
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                wasAnswered = true
                _incomingCall.value = IncomingCallUiState(isRinging = false)
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                val wasRinging = lastCallState == TelephonyManager.CALL_STATE_RINGING
                _incomingCall.value = IncomingCallUiState(isRinging = false)
                if (wasRinging && !wasAnswered && lastCallerNumber.isNotBlank()) {
                    maybeSendMissedCallAutoReply(lastCallerNumber, lastCallerName)
                }
                lastCallerNumber = ""
                lastCallerName = ""
                wasAnswered = false
            }
        }
        lastCallState = state
    }

    @SuppressLint("MissingPermission")
    fun answerIncomingCall() {
        val hasAnswer = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ANSWER_PHONE_CALLS
        ) == PackageManager.PERMISSION_GRANTED
        if (hasAnswer) {
            runCatching {
                @Suppress("DEPRECATION")
                telecomManager.acceptRingingCall()
                wasAnswered = true
                _incomingCall.value = IncomingCallUiState(isRinging = false)
                appendLog("Answered call from ${_incomingCall.value.callerName.ifBlank { "caller" }}")
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun declineIncomingCall() {
        val hasAnswer = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ANSWER_PHONE_CALLS
        ) == PackageManager.PERMISSION_GRANTED
        if (hasAnswer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                @Suppress("DEPRECATION")
                telecomManager.endCall()
                _incomingCall.value = IncomingCallUiState(isRinging = false)
                appendLog("Declined call")
            }
        }
    }

    private fun maybeSendMissedCallAutoReply(number: String, displayName: String) {
        scope.launch {
            val isRiding = rideRepository.rideState.value.isRiding
            val settings = prefsRepository.settingsFlow.first()
            if (!isRiding || !settings.autoReplyMissedCalls) return@launch

            val now = System.currentTimeMillis()
            val prevSent = lastAutoReplySentMs[number] ?: 0L
            if (now - prevSent < AUTO_REPLY_COOLDOWN_MS) {
                appendLog("Skipped auto-reply to $displayName (15-min cooldown)")
                return@launch
            }

            if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return@launch
            }

            runCatching {
                val smsManager = context.getSystemService(SmsManager::class.java)
                smsManager?.sendTextMessage(
                    number,
                    null,
                    "I'm riding, will call back",
                    null,
                    null
                )
                lastAutoReplySentMs[number] = now
                appendLog("Auto-replied via SMS to $displayName")
            }
        }
    }

    fun appendLog(summary: String) {
        _logs.update { current ->
            (listOf(CommsLogEntry(System.currentTimeMillis(), summary)) + current).take(20)
        }
    }

    companion object {
        private const val AUTO_REPLY_COOLDOWN_MS = 15 * 60 * 1000L
    }
}
