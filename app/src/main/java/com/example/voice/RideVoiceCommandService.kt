package com.example.voice

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.example.RideModeApp
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

data class VoiceCommandUiState(
    val isListening: Boolean = false,
    val handsFreeEnabled: Boolean = false,
    val isAvailable: Boolean = true,
    val audioLevel: Float = 0f,
    val lastTranscript: String = "",
    val statusBanner: String = "Tap VOICE to command Navigation, Music, or SOS",
    val confirmedCategory: VoiceCommandCategory = VoiceCommandCategory.NONE,
    val confirmedActionLabel: String = "",
    val confirmedTranscript: String = "",
    val confirmedIsError: Boolean = false,
    val confirmationId: Long = 0L
)

/**
 * Bound Android Service wrapping SpeechRecognizer on the Main Looper so riders can trigger
 * Navigation, Media playback/volume, and SOS hands-free while riding.
 */
class RideVoiceCommandService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): RideVoiceCommandService = this@RideVoiceCommandService
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var speechRecognizer: SpeechRecognizer? = null
    private var app: RideModeApp? = null
    private var audioManager: AudioManager? = null
    private var focusHeld = false

    private val listenFocusRequest: AudioFocusRequest = AudioFocusRequest.Builder(
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
    )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setAcceptsDelayedFocusGain(false)
        .setOnAudioFocusChangeListener { }
        .build()

    private val _uiState = MutableStateFlow(VoiceCommandUiState())
    val uiState: StateFlow<VoiceCommandUiState> = _uiState.asStateFlow()

    private val _parsedActions = MutableSharedFlow<VoiceAction>(extraBufferCapacity = 8)
    val parsedActions: SharedFlow<VoiceAction> = _parsedActions.asSharedFlow()

    private val restartRunnable = Runnable {
        if (_uiState.value.handsFreeEnabled && !_uiState.value.isListening) {
            startListeningInternal(speakPrompt = false)
        }
    }

    override fun onCreate() {
        super.onCreate()
        app = application as? RideModeApp
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val available = SpeechRecognizer.isRecognitionAvailable(this)
        _uiState.update { it.copy(isAvailable = available) }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    fun startSingleCommand() {
        mainHandler.post {
            mainHandler.removeCallbacks(restartRunnable)
            startListeningInternal(speakPrompt = true)
        }
    }

    fun stopListening() {
        mainHandler.post {
            mainHandler.removeCallbacks(restartRunnable)
            runCatching { speechRecognizer?.stopListening() }
            runCatching { speechRecognizer?.cancel() }
            abandonListenAudioFocus()
            _uiState.update { it.copy(isListening = false, audioLevel = 0f) }
        }
    }

    fun setHandsFreeEnabled(enabled: Boolean) {
        mainHandler.post {
            _uiState.update {
                it.copy(
                    handsFreeEnabled = enabled,
                    statusBanner = if (enabled) "Hands-free voice active" else "Tap VOICE for commands"
                )
            }
            if (enabled) {
                startListeningInternal(speakPrompt = false)
            } else {
                mainHandler.removeCallbacks(restartRunnable)
                stopListening()
            }
        }
    }

    fun reportConfirmation(
        category: VoiceCommandCategory,
        label: String,
        transcript: String,
        isError: Boolean = false
    ) {
        mainHandler.post {
            val nextId = System.currentTimeMillis().coerceAtLeast(_uiState.value.confirmationId + 1L)
            _uiState.update {
                it.copy(
                    confirmedCategory = category,
                    confirmedActionLabel = label,
                    confirmedTranscript = transcript,
                    confirmedIsError = isError,
                    confirmationId = nextId,
                    statusBanner = if (isError) label else "Confirmed: $label"
                )
            }
        }
    }

    fun dismissConfirmation() {
        mainHandler.post {
            _uiState.update {
                it.copy(
                    confirmedCategory = VoiceCommandCategory.NONE,
                    confirmedActionLabel = "",
                    confirmedTranscript = "",
                    confirmedIsError = false,
                    confirmationId = 0L
                )
            }
        }
    }

    private fun requestListenAudioFocus() {
        if (!focusHeld) {
            runCatching {
                audioManager?.requestAudioFocus(listenFocusRequest)
                focusHeld = true
            }
        }
    }

    private fun abandonListenAudioFocus() {
        if (focusHeld) {
            runCatching { audioManager?.abandonAudioFocusRequest(listenFocusRequest) }
            focusHeld = false
        }
    }

    private fun startListeningInternal(speakPrompt: Boolean) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            _uiState.update {
                it.copy(
                    isListening = false,
                    audioLevel = 0f,
                    statusBanner = "Microphone permission required for voice commands"
                )
            }
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            _uiState.update {
                it.copy(
                    isAvailable = false,
                    isListening = false,
                    audioLevel = 0f,
                    confirmedCategory = VoiceCommandCategory.ERROR,
                    confirmedActionLabel = "SPEECH SERVICE UNAVAILABLE",
                    confirmedTranscript = "Install Google Speech Services for voice control",
                    confirmedIsError = true,
                    confirmationId = System.currentTimeMillis(),
                    statusBanner = "Speech recognition service unavailable on this device"
                )
            }
            return
        }

        // Pause listening if crash alert or incoming call overlay is currently active
        val rideState = app?.rideRepository?.rideState?.value
        val callState = app?.rideCallManager?.incomingCall?.value
        if (rideState?.isCrashAlertActive == true || callState?.isRinging == true) {
            scheduleHandsFreeRestartIfEnabled(3_000L)
            return
        }

        val beginRecognizer = {
            runCatching {
                requestListenAudioFocus()
                speechRecognizer?.destroy()
                val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
                speechRecognizer = recognizer
                recognizer.setRecognitionListener(createListener())

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                    )
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_400L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_100L)
                }
                _uiState.update {
                    it.copy(
                        isListening = true,
                        audioLevel = 0.15f,
                        lastTranscript = "",
                        statusBanner = "Listening... 'Navigate to...', 'Play music', 'Next', 'ETA'"
                    )
                }
                recognizer.startListening(intent)
            }.onFailure { err ->
                abandonListenAudioFocus()
                _uiState.update {
                    it.copy(
                        isListening = false,
                        audioLevel = 0f,
                        statusBanner = err.localizedMessage ?: "Voice listener error"
                    )
                }
                scheduleHandsFreeRestartIfEnabled(1_500L)
            }
        }

        if (speakPrompt && app != null) {
            app?.voiceNavigator?.speakPriority("Listening") {
                mainHandler.post { beginRecognizer() }
            }
        } else {
            beginRecognizer()
        }
    }

    private fun createListener() = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _uiState.update { it.copy(isListening = true) }
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onRmsChanged(rmsdB: Float) {
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.08f, 1f)
            _uiState.update { current ->
                if (current.isListening) current.copy(audioLevel = normalized) else current
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            abandonListenAudioFocus()
            _uiState.update { it.copy(isListening = false, audioLevel = 0f) }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
            if (partial.isNotBlank()) {
                _uiState.update {
                    it.copy(
                        lastTranscript = partial,
                        statusBanner = "Hearing: \"$partial\""
                    )
                }
            }
        }

        override fun onError(error: Int) {
            abandonListenAudioFocus()
            val retryDelayMs = when (error) {
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 2_200L
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 3_000L
                else -> 1_400L
            }
            _uiState.update {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        if (it.handsFreeEnabled) "Hands-free standby..." else "Didn't catch that — tap VOICE again"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        "Grant Microphone permission to use Voice"
                    SpeechRecognizer.ERROR_AUDIO ->
                        "Microphone busy — check headset connection"
                    else -> "Voice error ($error)"
                }
                val shouldShowErrorCard = !it.handsFreeEnabled &&
                    error != SpeechRecognizer.ERROR_CLIENT &&
                    error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                val nextConfId = if (shouldShowErrorCard) {
                    System.currentTimeMillis().coerceAtLeast(it.confirmationId + 1L)
                } else {
                    it.confirmationId
                }
                it.copy(
                    isListening = false,
                    audioLevel = 0f,
                    statusBanner = msg,
                    confirmedCategory = if (shouldShowErrorCard) VoiceCommandCategory.ERROR else it.confirmedCategory,
                    confirmedActionLabel = if (shouldShowErrorCard) msg else it.confirmedActionLabel,
                    confirmedTranscript = if (shouldShowErrorCard) "" else it.confirmedTranscript,
                    confirmedIsError = if (shouldShowErrorCard) true else it.confirmedIsError,
                    confirmationId = nextConfId
                )
            }
            if (error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                scheduleHandsFreeRestartIfEnabled(retryDelayMs)
            }
        }

        override fun onResults(results: Bundle?) {
            abandonListenAudioFocus()
            val matches = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
            val best = matches.firstOrNull().orEmpty()
            val action = matches.asSequence()
                .map { VoiceCommandParser.parse(it) }
                .firstOrNull { it !is VoiceAction.Unrecognized }
                ?: VoiceCommandParser.parse(best)
            val summary = VoiceCommandParser.describe(action)

            _uiState.update { current ->
                val nextId = if (best.isNotBlank()) {
                    System.currentTimeMillis().coerceAtLeast(current.confirmationId + 1L)
                } else {
                    current.confirmationId
                }
                current.copy(
                    isListening = false,
                    audioLevel = 0f,
                    lastTranscript = best,
                    statusBanner = if (best.isNotBlank()) "Heard: \"$best\"" else "No speech detected",
                    confirmedCategory = if (best.isNotBlank()) summary.category else current.confirmedCategory,
                    confirmedActionLabel = if (best.isNotBlank()) summary.label else current.confirmedActionLabel,
                    confirmedTranscript = if (best.isNotBlank()) best else current.confirmedTranscript,
                    confirmedIsError = if (best.isNotBlank()) summary.isError else current.confirmedIsError,
                    confirmationId = nextId
                )
            }
            if (best.isNotBlank()) {
                _parsedActions.tryEmit(action)
            }
            scheduleHandsFreeRestartIfEnabled(2_500L)
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun scheduleHandsFreeRestartIfEnabled(delayMs: Long) {
        if (_uiState.value.handsFreeEnabled) {
            mainHandler.removeCallbacks(restartRunnable)
            mainHandler.postDelayed(restartRunnable, delayMs)
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(restartRunnable)
        abandonListenAudioFocus()
        runCatching { speechRecognizer?.destroy() }
        speechRecognizer = null
        super.onDestroy()
    }
}
