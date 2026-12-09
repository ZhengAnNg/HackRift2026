package com.truthlens.app.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.truthlens.app.R
import com.truthlens.app.api.ApiClient
import com.truthlens.app.api.VerifyOutcome
import com.truthlens.app.ui.AssistantPanel
import kotlinx.coroutines.CompletableDeferred
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

// Owned by the app process. All methods are called on the main thread.
internal object CaptureOverlay {
    private var controls: ComposeView? = null
    private var trigger: ImageButton? = null
    private var refreshPlacement: (() -> Unit)? = null
    private var lifecycle: OverlayLifecycle? = null
    private var voiceSession: VoiceSession? = null
    private var voiceSequence = 0L
    private var pendingScreenshot: CompletableDeferred<Screenshot>? = null
    private val recordedClip = mutableStateOf<File?>(null)
    val hasRecordedClip: Boolean get() = recordedClip.value?.isFile == true
    var requestId = 0L
        private set
    private var busy = false
    private var expanded = false

    private data class Screenshot(val frame: Bitmap?, val message: String)

    private class VoiceSession(val id: Long) {
        val result = CompletableDeferred<Result<String>>()
        var dismiss: (() -> Unit)? = null
    }

    fun enable(context: Context): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        if (trigger != null) return true

        val windows = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val owner = OverlayLifecycle()
        val maxMenuHeight = mutableIntStateOf(360)
        val buttons = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            background = surface(context, INK, 20, TEAL)
            clipToOutline = true
            setContent {
                MaterialTheme {
                    Surface {
                        AssistantPanel(
                            verify = { question, language -> verifyScreen(context, question, language) },
                            modifier = Modifier.heightIn(max = maxMenuHeight.intValue.dp),
                            listenInForeground = { language -> listenInForeground(context, language) },
                            compact = true,
                            onClose = {
                                expanded = false
                                updateControls()
                            },
                        )
                    }
                }
            }
        }
        val preferences = context.getSharedPreferences("floating_button", Context.MODE_PRIVATE)
        val buttonSize = context.dp(62)
        var dockRight = preferences.getBoolean("right", true)
        var verticalPosition = preferences.getFloat("vertical", 0.5f).coerceIn(0f, 1f)
        var dragging = false
        val toggle = ImageButton(context).apply {
            setImageResource(R.drawable.suscheck_floating_eye)
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = null
            alpha = COLLAPSED_ALPHA
            setPadding(0, 0, 0, 0)
            filterTouchesWhenObscured = true
            setOnClickListener {
                expanded = !expanded
                updateControls()
            }
        }
        fun windowParams(width: Int, height: Int) = WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        val params = windowParams(buttonSize, buttonSize)
        val menuParams = windowParams(context.dp(280), WindowManager.LayoutParams.WRAP_CONTENT)
        val margin = context.dp(8)
        fun verticalTravel(availableHeight: Int): Int =
            (availableHeight - buttonSize - 2 * margin).coerceAtLeast(0)

        fun placeMenu(available: Point, buttonLeft: Int) {
            if (!expanded || !toggle.isAttachedToWindow) {
                if (buttons.isAttachedToWindow) windows.removeViewImmediate(buttons)
                return
            }
            // Keep the composition alive while Android prompts for capture consent.
            if (toggle.visibility != View.VISIBLE) {
                buttons.visibility = View.GONE
                return
            }
            buttons.visibility = View.VISIBLE
            val width = context.dp(280).coerceAtMost(available.x)
            val gap = context.dp(6)
            val below = params.y + buttonSize + gap
            val belowSpace = available.y - below
            val aboveSpace = params.y - gap
            val openBelow = belowSpace >= context.dp(360) || belowSpace >= aboveSpace
            val space = if (openBelow) belowSpace else aboveSpace
            maxMenuHeight.intValue = (space / context.resources.displayMetrics.density)
                .toInt().coerceIn(1, 360)
            val height = buttons.height.coerceAtMost(context.dp(maxMenuHeight.intValue))
            val top = if (openBelow) below else params.y - gap - height
            val x = if (dockRight) buttonLeft + buttonSize - width else buttonLeft
            val nextX = x.coerceIn(0, (available.x - width).coerceAtLeast(0))
            val nextY = top.coerceIn(0, (available.y - height).coerceAtLeast(0))
            val changed = menuParams.width != width || menuParams.x != nextX || menuParams.y != nextY
            menuParams.gravity = Gravity.TOP or Gravity.LEFT
            menuParams.width = width
            menuParams.x = nextX
            menuParams.y = nextY
            if (!buttons.isAttachedToWindow) {
                windows.addView(buttons, menuParams)
            } else if (changed) {
                windows.updateViewLayout(buttons, menuParams)
            }
        }

        fun place(x: Int? = null, y: Int? = null) {
            val available = overlaySpace(windows)
            val maxX = (available.x - buttonSize).coerceAtLeast(0)
            val maxY = (available.y - buttonSize).coerceAtLeast(0)
            val insetX = margin.coerceAtMost(maxX / 2)
            val insetY = margin.coerceAtMost(maxY / 2)
            val left = insetX
            val right = maxX - insetX
            val top = insetY
            val bottom = maxY - insetY
            val horizontalGravity = if (x == null && dockRight) Gravity.RIGHT else Gravity.LEFT
            val nextX = x?.coerceIn(left, right) ?: insetX
            val nextY = (y ?: (margin + verticalTravel(available.y) * verticalPosition).roundToInt())
                .coerceIn(top, bottom)
            val nextGravity = Gravity.TOP or horizontalGravity
            if (params.x != nextX || params.y != nextY || params.gravity != nextGravity) {
                params.gravity = nextGravity
                params.x = nextX
                params.y = nextY
                if (toggle.isAttachedToWindow) windows.updateViewLayout(toggle, params)
            }
            placeMenu(available, if (horizontalGravity == Gravity.RIGHT) maxX - nextX else nextX)
        }
        toggle.setOnTouchListener(object : View.OnTouchListener {
            private val slop = ViewConfiguration.get(context).scaledTouchSlop
            private var startX = 0f
            private var startY = 0f
            private var windowX = 0
            private var windowY = 0

            override fun onTouch(target: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = event.rawX
                        startY = event.rawY
                        windowX = if (dockRight) {
                            overlaySpace(windows).x - buttonSize - params.x
                        } else {
                            params.x
                        }
                        windowY = params.y
                        target.isPressed = true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - startX
                        val dy = event.rawY - startY
                        if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                            dragging = true
                            target.isPressed = false
                        }
                        if (dragging) place(windowX + dx.roundToInt(), windowY + dy.roundToInt())
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        target.isPressed = false
                        if (dragging) {
                            dragging = false
                            if (event.actionMasked == MotionEvent.ACTION_UP) {
                                val available = overlaySpace(windows)
                                dockRight = params.x + buttonSize / 2 >= available.x / 2
                                val travel = verticalTravel(available.y)
                                if (travel > 0) {
                                    verticalPosition = ((params.y - context.dp(8)).toFloat() / travel)
                                        .coerceIn(0f, 1f)
                                }
                                preferences.edit().putBoolean("right", dockRight)
                                    .putFloat("vertical", verticalPosition).apply()
                            }
                            place()
                        } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                            target.performClick()
                        }
                    }
                }
                return true
            }
        })
        toggle.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!dragging) toggle.post { if (trigger === toggle && !dragging) place() }
        }
        buttons.addOnLayoutChangeListener { _, _, top, _, bottom, _, previousTop, _, previousBottom ->
            if (bottom - top != previousBottom - previousTop) {
                buttons.post { if (controls === buttons && !dragging) place() }
            }
        }
        try {
            place()
            windows.addView(toggle, params)
            controls = buttons
            trigger = toggle
            lifecycle = owner
            refreshPlacement = { place() }
            updateControls()
        } catch (error: RuntimeException) {
            if (trigger === toggle) disable() else owner.destroy()
            Log.w("TruthLensOverlay", "Could not attach floating button", error)
            message(context, "Couldn't show the floating button. Check overlay permission.")
        }
        return trigger != null
    }

    fun isReadyAfterServiceRestart(refreshWindow: Boolean): Boolean {
        val button = trigger
        return busy || expanded ||
            (!refreshWindow && button?.isAttachedToWindow == true && button.windowVisibility == View.VISIBLE)
    }

    fun isPending(id: Long): Boolean = busy && id == requestId

    fun hideForCapture() {
        trigger?.visibility = View.GONE
        refreshPlacement?.invoke()
    }

    fun showRecording(id: Long) {
        if (!isPending(id)) return
        recordedClip.value = null
    }

    fun complete(context: Context, id: Long, status: String, clip: File? = null, frame: Bitmap? = null) {
        if (!isPending(id)) {
            frame?.recycle()
            return
        }

        val screenshot = pendingScreenshot
        pendingScreenshot = null
        busy = false
        if (clip != null) recordedClip.value = clip
        updateControls()
        if (screenshot == null) {
            frame?.recycle()
            message(context, status)
        } else if (!screenshot.complete(Screenshot(frame, status))) {
            frame?.recycle()
        }
    }

    fun disable() {
        val view = trigger
        val menu = controls
        controls = null
        trigger = null
        refreshPlacement = null
        cancelVoice()
        pendingScreenshot?.cancel()
        pendingScreenshot = null
        lifecycle?.destroy()
        lifecycle = null
        busy = false
        expanded = false
        if (view != null) {
            val windows = view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (menu?.isAttachedToWindow == true) windows.removeViewImmediate(menu)
            if (view.isAttachedToWindow) windows.removeViewImmediate(view)
        }
    }

    fun message(context: Context, text: String) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    private fun updateControls() {
        if (!expanded) cancelVoice()
        trigger?.contentDescription = if (expanded) "Close SusCheck controls" else "Open SusCheck controls"
        trigger?.alpha = if (expanded) 1f else COLLAPSED_ALPHA
        trigger?.visibility = View.VISIBLE
        refreshPlacement?.invoke()
    }

    fun startRecording(context: Context) {
        requestCapture(context, recordVideo = true)
    }

    private suspend fun verifyScreen(context: Context, question: String?, language: String): VerifyOutcome {
        if (busy) return VerifyOutcome.Failed("CAPTURE_BUSY", "A screen capture is already running.", true)

        val pending = CompletableDeferred<Screenshot>()
        pendingScreenshot = pending
        requestCapture(context, recordVideo = false)
        val result = try {
            pending.await()
        } finally {
            if (pendingScreenshot === pending) {
                pendingScreenshot = null
                pending.cancel()
                busy = false
                context.stopService(Intent(context, CaptureService::class.java))
                updateControls()
            }
        }
        val frame = result.frame
            ?: return VerifyOutcome.Failed("CAPTURE_FAILED", result.message, true)
        try {
            return ApiClient.verify(frame, question, language)
        } finally {
            frame.recycle()
        }
    }

    private suspend fun listenInForeground(context: Context, language: String): Result<String> {
        cancelVoice()
        val session = VoiceSession(++voiceSequence)
        voiceSession = session
        try {
            context.startActivity(Intent(context, VoiceCaptureActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                putExtra(EXTRA_REQUEST, session.id)
                putExtra(VoiceCaptureActivity.EXTRA_LANGUAGE, language)
            })
        } catch (_: RuntimeException) {
            voiceSession = null
            return Result.failure(IllegalStateException("Couldn’t start listening. Try again or use Check screen."))
        }
        return try {
            session.result.await()
        } finally {
            if (voiceSession === session) cancelVoice()
        }
    }

    fun attachVoiceActivity(id: Long, dismiss: () -> Unit): Boolean {
        val session = voiceSession?.takeIf { it.id == id } ?: return false
        session.dismiss = dismiss
        return true
    }

    fun finishVoice(id: Long, result: Result<String>) {
        val session = voiceSession?.takeIf { it.id == id } ?: return
        voiceSession = null
        session.result.complete(result)
    }

    private fun cancelVoice() {
        val session = voiceSession ?: return
        voiceSession = null
        session.result.cancel()
        session.dismiss?.invoke()
    }

    @Suppress("DEPRECATION")
    private fun overlaySpace(windows: WindowManager): Point {
        if (Build.VERSION.SDK_INT < 30) return Point().also { windows.defaultDisplay.getSize(it) }
        val metrics = windows.currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
        )
        return Point(
            metrics.bounds.width() - insets.left - insets.right,
            metrics.bounds.height() - insets.top - insets.bottom,
        )
    }

    private fun surface(context: Context, fill: Int, radius: Int, stroke: Int) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = context.dp(radius).toFloat()
            setStroke(context.dp(1), stroke)
        }

    private fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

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

    fun reviewClip(context: Context) {
        val clip = recordedClip.value ?: return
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
    private const val COLLAPSED_ALPHA = 0.4f
    private val TEAL = Color.rgb(88, 224, 199)
    private val INK = Color.rgb(14, 33, 40)
}
