package com.truthlens.app.capture

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle

@Suppress("DEPRECATION")
class ConsentActivity : Activity() {
    private val id: Long
        get() = intent.getLongExtra(CaptureOverlay.EXTRA_REQUEST, 0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!CaptureOverlay.isPending(id)) {
            finish()
            return
        }
        if (savedInstanceState != null) return

        CaptureOverlay.hideForCapture()
        try {
            val manager = checkNotNull(getSystemService(MediaProjectionManager::class.java))
            startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CONSENT)
        } catch (_: RuntimeException) {
            CaptureOverlay.complete(this, id, "Couldn't open screen sharing. Try again.")
            finish()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CONSENT) return

        if (CaptureOverlay.isPending(id)) {
            if (resultCode == RESULT_OK && data != null) {
                try {
                    startForegroundService(Intent(this, CaptureService::class.java).apply {
                        putExtra(CaptureOverlay.EXTRA_REQUEST, id)
                        putExtra(CaptureOverlay.EXTRA_RECORD_VIDEO, intent.getBooleanExtra(CaptureOverlay.EXTRA_RECORD_VIDEO, false))
                        putExtra(CaptureService.EXTRA_CONSENT, data)
                    })
                } catch (_: RuntimeException) {
                    CaptureOverlay.complete(this, id, "Couldn't start screen capture. Try again.")
                }
            } else {
                CaptureOverlay.complete(this, id, "Screen sharing was cancelled. Try again when you're ready.")
            }
        }
        finish()
        overridePendingTransition(0, 0)
    }

    private companion object {
        private const val REQUEST_CONSENT = 1
    }
}
