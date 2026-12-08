package com.truthlens.app.capture

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.WindowManager
import android.view.WindowInsets
import java.io.IOException
import java.nio.ByteBuffer

class CaptureService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var requestId: Long? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var densityDpi = 0
    private var contentBounds = Rect()
    private var captureSizeReady = false
    private var recordVideo = false
    private var recording: SilentRecording? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopCapture("Android stopped screen sharing.")
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            val activeDisplay = display ?: return
            val oldReader = reader ?: return
            if (width <= 0 || height <= 0) return
            if (width == oldReader.width && height == oldReader.height) {
                captureSizeReady = true
                consumeFrame(oldReader)
                return
            }

            try {
                val newReader = createReader(width, height)
                reader = newReader
                contentBounds = Rect(0, 0, width, height)
                try {
                    activeDisplay.setSurface(null)
                    activeDisplay.resize(width, height, densityDpi)
                    activeDisplay.setSurface(newReader.surface)
                    captureSizeReady = true
                } finally {
                    oldReader.close()
                }
            } catch (_: RuntimeException) {
                finishCapture("The screen size changed and capture couldn't finish. Try again.")
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture("Screen capture stopped.")
            return START_NOT_STICKY
        }
        if (requestId != null) return START_NOT_STICKY

        val id = intent?.getLongExtra(CaptureOverlay.EXTRA_REQUEST, 0) ?: 0
        requestId = id
        recordVideo = intent?.getBooleanExtra(CaptureOverlay.EXTRA_RECORD_VIDEO, false) == true
        try {
            startForeground(NOTIFICATION_ID, makeNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            val consent = if (Build.VERSION.SDK_INT >= 33) {
                intent?.getParcelableExtra(EXTRA_CONSENT, Intent::class.java)
            } else {
                intent?.getParcelableExtra<Intent>(EXTRA_CONSENT)
            }
            if (!CaptureOverlay.isPending(id) || consent == null) {
                finishCapture("Screen sharing was cancelled.")
                return START_NOT_STICKY
            }

            val manager = checkNotNull(getSystemService(MediaProjectionManager::class.java))
            val session = checkNotNull(manager.getMediaProjection(Activity.RESULT_OK, consent))
            projection = session
            session.registerCallback(projectionCallback, handler)
            // Give the consent window time to close before connecting a capture surface.
            handler.postDelayed({ startCapture(session) }, CONSENT_DISMISS_DELAY_MS)
        } catch (_: RuntimeException) {
            finishCapture("Couldn't start screen capture. Tap Check Screen to try again.")
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun startCapture(session: MediaProjection) {
        try {
            val windows = getSystemService(WINDOW_SERVICE) as WindowManager
            val size = if (Build.VERSION.SDK_INT >= 30) {
                val metrics = windows.maximumWindowMetrics
                val bounds = metrics.bounds
                val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                contentBounds = Rect(bars.left, bars.top, bounds.width() - bars.right, bounds.height() - bars.bottom)
                bounds
            } else {
                val metrics = android.util.DisplayMetrics()
                windows.defaultDisplay.getRealMetrics(metrics)
                Rect(0, 0, metrics.widthPixels, metrics.heightPixels).also { contentBounds = it }
            }
            densityDpi = resources.configuration.densityDpi
            if (recordVideo) {
                startRecording(session, size)
                return
            }
            // On Android 14+, wait for the selected window's actual size before reading pixels.
            captureSizeReady = Build.VERSION.SDK_INT < 34
            val output = createReader(size.width(), size.height())
            reader = output
            display = checkNotNull(session.createVirtualDisplay(
                "TruthLens screenshot", output.width, output.height, densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, output.surface, null, handler
            ))
            handler.postDelayed({
                finishCapture("No screen image arrived. Switch to a compatible app and try again.")
            }, FRAME_TIMEOUT_MS)
        } catch (_: RuntimeException) {
            finishCapture("Couldn't capture this screen. Try again.")
        } catch (_: IOException) {
            finishCapture("Couldn't prepare the video recording. Try again.")
        }
    }

    private fun startRecording(session: MediaProjection, size: Rect) {
        val output = SilentRecording.prepare(this, size.width(), size.height())
        recording = output
        display = checkNotNull(session.createVirtualDisplay(
            "TruthLens recording", output.width, output.height, densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, output.recorder.surface, null, handler
        ))
        output.recorder.setOnErrorListener { _, _, _ ->
            finishCapture("Recording failed. Try again.")
        }
        output.start()
        requestId?.let { CaptureOverlay.showRecording(it) }
        handler.postDelayed({ stopCapture("Recording stopped.") }, SilentRecording.DURATION_MS)
    }

    private fun createReader(width: Int, height: Int): ImageReader =
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ output -> consumeFrame(output) }, handler)
        }

    private fun rgbaToBitmap(
        pixels: ByteArray,
        width: Int,
        height: Int
    ): Bitmap? {
        if (width <= 0 || height <= 0) return null

        val expectedSize = width.toLong() * height * 4
        if (expectedSize != pixels.size.toLong()) return null

        val argbPixels = IntArray(width * height)

        for (i in argbPixels.indices) {
            val offset = i * 4

            val r = pixels[offset].toInt() and 0xFF
            val g = pixels[offset + 1].toInt() and 0xFF
            val b = pixels[offset + 2].toInt() and 0xFF
            val a = pixels[offset + 3].toInt() and 0xFF

            argbPixels[i] = android.graphics.Color.argb(a, r, g, b)
        }

        return Bitmap.createBitmap(
            argbPixels,
            width,
            height,
            Bitmap.Config.ARGB_8888
        )
    }

    private fun consumeFrame(output: ImageReader) {
        if (!captureSizeReady || reader !== output) return

        try {
            val image = output.acquireLatestImage() ?: return
            val frame = image.use {
                val plane = it.planes.single()
                val pixels = NativeFrame.copyVisibleRgba(
                plane.buffer.slice(),
                it.width,
                it.height,
                plane.rowStride,
                plane.pixelStride,
                contentBounds.left,
                contentBounds.top,
                contentBounds.right,
                contentBounds.bottom
            )

            pixels?.let { rgba ->
                rgbaToBitmap(rgba, it.width, it.height)
            }
        }
            finishCapture(if (frame != null) {
                "Screen captured."
            } else {
                "The screen is blank or protected. Open a different screen and try again."
            }, frame = frame)
        } catch (_: RuntimeException) {
            finishCapture("Couldn't read the screen image. Try again.")
        }
    }

    private fun makeNotification(): Notification {
        checkNotNull(getSystemService(NotificationManager::class.java)).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Screen capture", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, CaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("TruthLens screen capture")
            .setContentText(if (recordVideo) "Recording a silent video" else "Taking one screenshot")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop capture", stop).build())
            .build()
    }

    private fun stopCapture(status: String) {
        finishCapture(status, keepRecording = recording != null)
    }

    private fun finishCapture(status: String, keepRecording: Boolean = false, frame: Bitmap? = null) {
        val id = requestId
        requestId = null
        // Disconnect the producer before asking MediaRecorder to finalize the MP4.
        display?.release()
        display = null
        val clip = recording?.finish(keepRecording)
        recording = null
        releaseCapture()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        if (id != null) {
            val message = when {
                clip != null -> "Recording saved. Tap Review clip to check it."
                keepRecording -> "Couldn't save this recording. Try recording for a little longer."
                else -> status
            }
            CaptureOverlay.complete(this, id, message, clip, frame)
        } else {
            frame?.recycle()
        }
    }

    private fun releaseCapture() {
        handler.removeCallbacksAndMessages(null)
        projection?.unregisterCallback(projectionCallback)
        display?.release()
        display = null
        recording?.finish(keep = false)
        recording = null
        reader?.close()
        reader = null
        projection?.stop()
        projection = null
    }

    override fun onDestroy() {
        releaseCapture()
        requestId?.let { CaptureOverlay.complete(this, it, "Screen capture stopped.") }
        requestId = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_CONSENT = "projectionConsent"
        const val ACTION_STOP = "com.truthlens.capture.STOP"
        private const val CHANNEL_ID = "screen_capture"
        private const val NOTIFICATION_ID = 1
        private const val CONSENT_DISMISS_DELAY_MS = 350L
        private const val FRAME_TIMEOUT_MS = 2500L
    }
}
