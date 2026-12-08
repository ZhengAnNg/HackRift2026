package com.truthlens.app.capture

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

// Owned by the app process. All methods are called on the main thread.
internal object CaptureOverlay {
    private var panel: LinearLayout? = null
    private var recordButton: Button? = null
    private var screenshotButton: Button? = null
    private var reviewButton: Button? = null
    private var recordedClip: File? = null
    private var recording = false
    var requestId = 0L
        private set
    private var busy = false

    fun enable(context: Context) {
        if (panel != null || !Settings.canDrawOverlays(context)) return

        val windows = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val record = makeButton(context, "Record screen") {
            if (recording) {
                context.startService(Intent(context, CaptureService::class.java).setAction(CaptureService.ACTION_STOP))
            } else {
                requestCapture(context, recordVideo = true)
            }
        }
        val screenshot = makeButton(context, "Check Screen") {
            requestCapture(context, recordVideo = false)
        }
        val review = makeButton(context, "Review clip") { reviewClip(context) }
        val view = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(record)
            addView(screenshot)
            addView(review)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        try {
            windows.addView(view, params)
            panel = view
            recordButton = record
            screenshotButton = screenshot
            reviewButton = review
            updateControls()
        } catch (_: RuntimeException) {
            message(context, "Couldn't show the floating button. Check overlay permission.")
        }
    }

    fun isPending(id: Long): Boolean = busy && id == requestId

    fun hideForCapture() {
        panel?.visibility = View.GONE
    }

    fun showRecording(id: Long) {
        if (!isPending(id)) return
        recording = true
        recordedClip = null
        updateControls()
    }

    fun complete(context: Context, id: Long, status: String, clip: File? = null) {
        if (!isPending(id)) return

        busy = false
        recording = false
        if (clip != null) recordedClip = clip
        updateControls()
        message(context, status)
    }

    fun disable() {
        val view = panel
        panel = null
        recordButton = null
        screenshotButton = null
        reviewButton = null
        busy = false
        recording = false
        if (view != null && view.isAttachedToWindow) {
            val windows = view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            windows.removeViewImmediate(view)
        }
    }

    fun message(context: Context, text: String) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    private fun makeButton(context: Context, label: String, click: () -> Unit) =
        Button(context).apply {
            text = label
            textSize = 16f
            isAllCaps = false
            filterTouchesWhenObscured = true
            setOnClickListener { click() }
        }

    private fun updateControls() {
        recordButton?.text = if (recording) "Stop recording" else "Record screen"
        screenshotButton?.visibility = if (recording) View.GONE else View.VISIBLE
        reviewButton?.visibility = if (!recording && recordedClip?.isFile == true) View.VISIBLE else View.GONE
        panel?.visibility = View.VISIBLE
    }

    private fun requestCapture(context: Context, recordVideo: Boolean) {
        if (busy) return
        busy = true
        val id = ++requestId
        try {
            context.startActivity(Intent(context, ConsentActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                putExtra(EXTRA_REQUEST, id)
                putExtra(EXTRA_RECORD_VIDEO, recordVideo)
            })
        } catch (_: RuntimeException) {
            complete(context, id, "Couldn't open screen sharing. Try again.")
        }
    }

    private fun reviewClip(context: Context) {
        val clip = recordedClip ?: return
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.recordings", clip)
            context.startActivity(Intent(Intent.ACTION_SEND).apply {
                setClass(context, SharedVideoActivity::class.java)
                type = "video/mp4"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: RuntimeException) {
            message(context, "Couldn't open the recorded clip.")
        }
    }

    const val EXTRA_REQUEST = "captureRequest"
    const val EXTRA_RECORD_VIDEO = "recordVideo"
}
