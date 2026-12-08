package com.truthlens.app.capture

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.truthlens.app.ui.AssistantLanguage
import com.truthlens.app.ui.QuestionRecognizer

/** Keeps while-in-use microphone access active over the app the user wants to check. */
@Suppress("DEPRECATION")
class VoiceCaptureActivity : Activity() {
    private val requestId get() = intent.getLongExtra(CaptureOverlay.EXTRA_REQUEST, 0)
    private val language get() = AssistantLanguage.fromCode(intent.getStringExtra(EXTRA_LANGUAGE))
    private val handler = Handler(Looper.getMainLooper())
    private val recognizer by lazy { QuestionRecognizer(this) }
    private var started = false
    private var result: Result<String>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!CaptureOverlay.attachVoiceActivity(requestId, ::dismiss)) {
            dismiss()
            return
        }
        if (savedInstanceState == null && !hasMicrophonePermission()) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) startListening()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_MICROPHONE) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            if (hasWindowFocus()) startListening()
        } else {
            fail(language.text(
                "Microphone access is off. You can still use Check screen.",
                "未开启麦克风权限。你仍然可以直接检查屏幕。",
            ))
        }
    }

    private fun hasMicrophonePermission(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun startListening() {
        if (started || isFinishing || !hasMicrophonePermission()) return
        started = true
        handler.postDelayed({
            fail(language.text("I didn’t hear a question. Try again or use Check screen.", "没有听到问题。请重试或直接检查屏幕。"))
        }, LISTEN_TIMEOUT_MS)
        recognizer.listen(language, { question ->
            result = Result.success(question)
            dismiss()
        }, ::fail)
    }

    private fun fail(message: String) {
        result = Result.failure(IllegalStateException(message))
        dismiss()
    }

    private fun dismiss() {
        handler.removeCallbacksAndMessages(null)
        if (started) recognizer.cancel()
        finish()
        overridePendingTransition(0, 0)
    }

    override fun onStop() {
        super.onStop()
        if (started && !isFinishing) dismiss()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (started) recognizer.cancel()
        super.onDestroy()
        if (!isChangingConfigurations) {
            val cancelled = language.text("Listening stopped. Tap Ask by voice to try again.", "语音识别已停止。请重新提问。")
            CaptureOverlay.finishVoice(requestId, result ?: Result.failure(IllegalStateException(cancelled)))
        }
    }

    companion object {
        internal const val EXTRA_LANGUAGE = "voiceLanguage"
        private const val REQUEST_MICROPHONE = 1
        private const val LISTEN_TIMEOUT_MS = 20_000L
    }
}
