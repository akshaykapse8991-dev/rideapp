package com.example.nav

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

/**
 * Shared TextToSpeech controller that requests transient audio focus with ducking
 * (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) so active music lowers cleanly during voice prompts
 * and restores immediately afterward.
 */
class VoiceNavigator(context: Context) : TextToSpeech.OnInitListener {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var isReady = false

    private val focusRequest: AudioFocusRequest = AudioFocusRequest.Builder(
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
    )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        .setAcceptsDelayedFocusGain(false)
        .setOnAudioFocusChangeListener { }
        .build()

    private var onUtteranceDoneCallback: (() -> Unit)? = null

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale.getDefault()
            tts?.setSpeechRate(1.05f)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    audioManager.abandonAudioFocusRequest(focusRequest)
                    val cb = onUtteranceDoneCallback
                    onUtteranceDoneCallback = null
                    cb?.invoke()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    audioManager.abandonAudioFocusRequest(focusRequest)
                    val cb = onUtteranceDoneCallback
                    onUtteranceDoneCallback = null
                    cb?.invoke()
                }
            })
            isReady = true
        }
    }

    fun speak(text: String, onDone: (() -> Unit)? = null) {
        if (!isReady || text.isBlank()) {
            onDone?.invoke()
            return
        }
        onUtteranceDoneCallback = onDone
        audioManager.requestAudioFocus(focusRequest)
        val id = UUID.randomUUID().toString()
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
        }
        val status = tts?.speak(text, TextToSpeech.QUEUE_ADD, params, id)
        if (status != TextToSpeech.SUCCESS) {
            audioManager.abandonAudioFocusRequest(focusRequest)
            onUtteranceDoneCallback = null
            onDone?.invoke()
        }
    }

    fun speakPriority(text: String, onDone: (() -> Unit)? = null) {
        if (!isReady || text.isBlank()) {
            onDone?.invoke()
            return
        }
        onUtteranceDoneCallback = onDone
        audioManager.requestAudioFocus(focusRequest)
        val id = UUID.randomUUID().toString()
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
        }
        val status = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, id)
        if (status != TextToSpeech.SUCCESS) {
            audioManager.abandonAudioFocusRequest(focusRequest)
            onUtteranceDoneCallback = null
            onDone?.invoke()
        }
    }

    fun shutdown() {
        audioManager.abandonAudioFocusRequest(focusRequest)
        onUtteranceDoneCallback = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        isReady = false
    }
}
