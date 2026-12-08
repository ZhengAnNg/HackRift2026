package com.truthlens.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.UUID

internal class QuestionRecognizer(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null

    fun listen(
        language: AssistantLanguage,
        onQuestion: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        cancel()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError(language.text(
                "Voice recognition is unavailable. You can still use Check screen.",
                "此设备无法使用语音识别。你仍然可以直接检查屏幕。",
            ))
            return
        }

        val startError = language.text(
            "Voice recognition could not start. You can still use Check screen.",
            "无法启动语音识别。你可以直接检查屏幕，或切换到 English。",
        )
        val noQuestion = language.text(
            "I didn’t hear a question. Try again or use Check screen.",
            "没有听到问题。请重试或直接检查屏幕。",
        )
        val session = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (_: RuntimeException) {
            onError(startError)
            return
        }
        recognizer = session
        session.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                if (recognizer !== session) return
                val question = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull { it.isNotBlank() }?.trim()
                cancel()
                if (question == null) onError(noQuestion)
                else onQuestion(question)
            }

            override fun onError(error: Int) {
                if (recognizer !== session) return
                cancel()
                onError(when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        noQuestion
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        language.text("Microphone access is off. You can still use Check screen.",
                            "未开启麦克风权限。你仍然可以直接检查屏幕。")
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> language.text(
                        "English recognition is unavailable. You can still use Check screen.",
                        "此设备无法使用普通话语音识别。你可以直接检查屏幕，或切换到 English。",
                    )
                    else -> language.text("Voice recognition stopped. Try again or use Check screen.",
                        "语音识别已停止。请重试或直接检查屏幕。")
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
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.speechTag)
        try {
            session.startListening(intent)
        } catch (_: RuntimeException) {
            cancel()
            onError(startError)
        }
    }

    fun cancel() {
        val session = recognizer
        recognizer = null
        session?.let {
            it.cancel()
            it.destroy()
        }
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
    private var pending: Pair<String, AssistantLanguage>? = null
    private var activeId: String? = null

    private val engine = TextToSpeech(context.applicationContext) { status ->
        main.post { initialize(status) }
    }

    private fun initialize(status: Int) {
        if (closed) return
        initialized = true
        ready = status == TextToSpeech.SUCCESS
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = finish(utteranceId, failed = false)
            @Deprecated("Required by UtteranceProgressListener")
            override fun onError(utteranceId: String?) = finish(utteranceId, failed = true)
            override fun onError(utteranceId: String?, errorCode: Int) =
                finish(utteranceId, failed = true)

            override fun onStop(utteranceId: String?, interrupted: Boolean) =
                finish(utteranceId, failed = false)
        })
        val answer = pending
        pending = null
        if (answer != null) speak(answer.first, answer.second)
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

    fun speak(text: String, language: AssistantLanguage) {
        stop()
        if (!initialized) {
            pending = text to language
            onSpeakingChanged(true)
            return
        }
        if (!ready || engine.setLanguage(language.voiceLocale) < TextToSpeech.LANG_AVAILABLE) {
            onError(language.text(
                "English audio is unavailable. You can still read the result.",
                "此设备无法播放普通话。你可以阅读结果，或切换到 English 后重新检查。",
            ))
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
