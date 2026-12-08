package com.truthlens.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

internal class QuestionRecognizer(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null

    fun listen(onQuestion: (String) -> Unit, onError: (String) -> Unit) {
        cancel()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("Voice recognition is unavailable. You can still use Check screen.")
            return
        }

        val session = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = session
        session.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                if (recognizer !== session) return
                val question = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull { it.isNotBlank() }?.trim()
                cancel()
                if (question == null) onError("I didn’t hear a question. Try again or use Check screen.")
                else onQuestion(question)
            }

            override fun onError(error: Int) {
                if (recognizer !== session) return
                cancel()
                onError(when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        "I didn’t hear a question. Try again or use Check screen."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        "Microphone access is off. You can still use Check screen."
                    else -> "Voice recognition stopped. Try again or use Check screen."
                })
            }

            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-SG")
        try {
            session.startListening(intent)
        } catch (_: RuntimeException) {
            cancel()
            onError("Voice recognition could not start. You can still use Check screen.")
        }
    }

    fun cancel() {
        val session = recognizer
        recognizer = null
        session?.destroy()
    }
}

internal class SpokenAnswer(
    context: Context,
    private val onSpeakingChanged: (Boolean) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var ready = false
    private var initialized = false
    private var closed = false
    private var pending: String? = null
    private var activeId: String? = null

    private val engine = TextToSpeech(context.applicationContext) { status ->
        main.post { initialize(status) }
    }

    private fun initialize(status: Int) {
        if (closed) return
        initialized = true
        ready = status == TextToSpeech.SUCCESS && engine.setLanguage(Locale.ENGLISH) >= 0
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = finish(utteranceId, failed = false)
            @Deprecated("Required by UtteranceProgressListener")
            override fun onError(utteranceId: String?) = finish(utteranceId, failed = true)
        })
        val answer = pending
        pending = null
        if (answer != null) speak(answer)
    }

    private fun finish(id: String?, failed: Boolean) {
        main.post {
            if (id != null && id == activeId) {
                activeId = null
                onSpeakingChanged(false)
                if (failed) onError("Audio stopped. You can still read the result.")
            }
        }
    }

    fun speak(text: String) {
        stop()
        if (!initialized) {
            pending = text
            return
        }
        if (!ready) {
            onError("English audio is unavailable. You can still read the result.")
            return
        }
        val id = UUID.randomUUID().toString()
        activeId = id
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS) {
            onSpeakingChanged(true)
        } else {
            finish(id, failed = true)
        }
    }

    fun stop() {
        pending = null
        activeId = null
        if (initialized) engine.stop()
        onSpeakingChanged(false)
    }

    fun close() {
        closed = true
        stop()
        engine.shutdown()
    }
}
