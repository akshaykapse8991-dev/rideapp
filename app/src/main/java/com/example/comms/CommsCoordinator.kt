package com.example.comms

import android.Manifest
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.example.data.RidePreferencesRepository
import com.example.nav.VoiceNavigator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

data class MessageVoiceState(
    val statusText: String = "Standby",
    val lastSender: String? = null,
    val lastSource: String? = null
)

/**
 * Coordinates incoming message read-aloud (honoring sender-only privacy mode) and hands-free
 * voice dictation + confirmation reply using SpeechRecognizer and Notification RemoteInput.
 */
class CommsCoordinator(
    private val context: Context,
    private val prefsRepository: RidePreferencesRepository,
    private val voiceNavigator: VoiceNavigator,
    private val callManager: RideCallManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _voiceState = MutableStateFlow(MessageVoiceState())
    val voiceState: StateFlow<MessageVoiceState> = _voiceState.asStateFlow()

    private var activeSpeechRecognizer: SpeechRecognizer? = null
    private var pendingMessage: CapturedMessage? = null
    private var draftedReply: String? = null

    fun isNotificationAccessEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val flat = ComponentName(context, RideNotificationListenerService::class.java).flattenToString()
        return enabled.contains(flat)
    }

    fun onIncomingMessage(message: CapturedMessage) {
        scope.launch {
            val settings = prefsRepository.settingsFlow.first()
            _voiceState.value = MessageVoiceState(
                statusText = "${message.sourceLabel} from ${message.sender}",
                lastSender = message.sender,
                lastSource = message.sourceLabel
            )
            callManager.appendLog("${message.sourceLabel} from ${message.sender}")

            if (!settings.readMessagesEnabled) return@launch

            if (settings.privacySenderOnly) {
                voiceNavigator.speak("New ${message.sourceLabel} message from ${message.sender}.")
                return@launch
            }

            pendingMessage = message
            val canReply = message.replyAction != null &&
                message.remoteInput != null &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED &&
                SpeechRecognizer.isRecognitionAvailable(context)

            if (!canReply) {
                voiceNavigator.speak("${message.sourceLabel} from ${message.sender}. ${message.text}")
            } else {
                voiceNavigator.speak("${message.sourceLabel} from ${message.sender}. ${message.text}. Reply?") {
                    scope.launch { listenForReplyDecision() }
                }
            }
        }
    }

    private fun listenForReplyDecision() {
        _voiceState.value = _voiceState.value.copy(statusText = "Listening: Reply yes or dictate...")
        listenOnce { spoken ->
            val lower = spoken.lowercase(Locale.US)
            if (lower.isBlank() || lower == "no" || lower == "cancel" || lower == "skip") {
                pendingMessage = null
                _voiceState.value = _voiceState.value.copy(statusText = "Standby")
                return@listenOnce
            }
            if (lower == "yes" || lower == "reply") {
                voiceNavigator.speakPriority("Speak your reply.") {
                    scope.launch { listenForDraftReply() }
                }
            } else {
                // Rider directly spoke the reply text
                confirmAndSendReply(spoken)
            }
        }
    }

    private fun listenForDraftReply() {
        _voiceState.value = _voiceState.value.copy(statusText = "Listening for reply text...")
        listenOnce { spoken ->
            if (spoken.isBlank()) {
                pendingMessage = null
                _voiceState.value = _voiceState.value.copy(statusText = "Reply cancelled")
                return@listenOnce
            }
            confirmAndSendReply(spoken)
        }
    }

    private fun confirmAndSendReply(replyText: String) {
        draftedReply = replyText
        _voiceState.value = _voiceState.value.copy(statusText = "Confirming: \"$replyText\"")
        voiceNavigator.speakPriority("Send $replyText? Say yes to send.") {
            scope.launch {
                listenOnce { decision ->
                    val lower = decision.lowercase(Locale.US)
                    val msg = pendingMessage
                    val draft = draftedReply
                    if (msg != null && !draft.isNullOrBlank() &&
                        (lower.contains("yes") || lower.contains("send") || lower.contains("ok"))
                    ) {
                        sendRemoteInputReply(msg, draft)
                    } else {
                        voiceNavigator.speakPriority("Cancelled.")
                        _voiceState.value = _voiceState.value.copy(statusText = "Reply cancelled")
                    }
                    pendingMessage = null
                    draftedReply = null
                }
            }
        }
    }

    private fun sendRemoteInputReply(message: CapturedMessage, replyText: String) {
        val action = message.replyAction ?: return
        val remoteInput = message.remoteInput ?: return
        runCatching {
            val intent = Intent()
            val bundle = Bundle().apply {
                putCharSequence(remoteInput.resultKey, replyText)
            }
            RemoteInput.addResultsToIntent(arrayOf(remoteInput), intent, bundle)
            action.actionIntent.send(context, 0, intent)
            voiceNavigator.speakPriority("Sent.")
            _voiceState.value = _voiceState.value.copy(statusText = "Replied to ${message.sender}")
            callManager.appendLog("Voice-replied to ${message.sender}")
        }.onFailure {
            voiceNavigator.speakPriority("Could not send reply.")
            _voiceState.value = _voiceState.value.copy(statusText = "Reply failed")
        }
    }

    private fun listenOnce(onResult: (String) -> Unit) {
        runCatching {
            activeSpeechRecognizer?.destroy()
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            activeSpeechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit

                override fun onError(error: Int) {
                    recognizer.destroy()
                    if (activeSpeechRecognizer === recognizer) activeSpeechRecognizer = null
                    onResult("")
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    recognizer.destroy()
                    if (activeSpeechRecognizer === recognizer) activeSpeechRecognizer = null
                    onResult(text)
                }
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer.startListening(intent)
        }.onFailure {
            onResult("")
        }
    }
}
