package com.truthlens.app.capture

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.FileProvider
import com.truthlens.app.R
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

// Owned by the app process. All methods are called on the main thread.
internal object CaptureOverlay {
    private var controls: LinearLayout? = null
    private var trigger: ImageButton? = null
    private var refreshPlacement: (() -> Unit)? = null
    private var reviewButton: Button? = null
    private var recordedClip: File? = null
    var requestId = 0L
        private set
    private var busy = false
    private var expanded = false

    fun enable(context: Context) {
        if (trigger != null || !Settings.canDrawOverlays(context)) return

        val windows = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val record = makeButton(context, "Record screen") {
            requestCapture(context, recordVideo = true)
        }
        val screenshot = makeButton(context, "Check Screen") {
            requestCapture(context, recordVideo = false)
        }
        val review = makeButton(context, "Review clip") { reviewClip(context) }
        val preferences = context.getSharedPreferences("floating_button", Context.MODE_PRIVATE)
        val buttonSize = context.dp(62)
        var dockRight = preferences.getBoolean("right", true)
        var verticalPosition = preferences.getFloat("vertical", 0.5f).coerceIn(0f, 1f)
        var dragging = false
        val toggle = ImageButton(context).apply {
            setImageResource(R.drawable.truthlens_eye)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = surface(context, INK, 22, INK)
            clipToOutline = true
            alpha = COLLAPSED_ALPHA
            setPadding(0, 0, 0, 0)
            filterTouchesWhenObscured = true
            setOnClickListener {
                expanded = !expanded
                updateControls()
            }
        }
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
            background = surface(context, INK, 20, TEAL)
            addView(screenshot)
            addView(record)
            addView(review)
        }
        fun windowParams(width: Int, height: Int) = WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        val params = windowParams(buttonSize, buttonSize)
        val menuParams = windowParams(context.dp(224), WindowManager.LayoutParams.WRAP_CONTENT)
        val margin = context.dp(8)
        fun verticalTravel(availableHeight: Int): Int =
            (availableHeight - buttonSize - 2 * margin).coerceAtLeast(0)

        fun placeMenu(available: Point, buttonLeft: Int) {
            if (!expanded || toggle.visibility != View.VISIBLE || !toggle.isAttachedToWindow) {
                if (buttons.isAttachedToWindow) windows.removeViewImmediate(buttons)
                return
            }
            val width = context.dp(224).coerceAtMost(available.x)
            buttons.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(available.y, View.MeasureSpec.AT_MOST),
            )
            val height = buttons.measuredHeight
            val gap = context.dp(6)
            val below = params.y + buttonSize + gap
            val top = if (below + height <= available.y) below else params.y - gap - height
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
        try {
            place()
            windows.addView(toggle, params)
            controls = buttons
            trigger = toggle
            refreshPlacement = { place() }
            reviewButton = review
            updateControls()
        } catch (_: RuntimeException) {
            message(context, "Couldn't show the floating button. Check overlay permission.")
        }
    }

    fun isPending(id: Long): Boolean = busy && id == requestId

    fun hideForCapture() {
        trigger?.visibility = View.GONE
        refreshPlacement?.invoke()
    }

    fun showRecording(id: Long) {
        if (!isPending(id)) return
        recordedClip = null
    }

    fun complete(context: Context, id: Long, status: String, clip: File? = null) {
        if (!isPending(id)) return

        busy = false
        if (clip != null) recordedClip = clip
        updateControls()
        message(context, status)
    }

    fun disable() {
        val view = trigger
        val menu = controls
        controls = null
        trigger = null
        refreshPlacement = null
        reviewButton = null
        busy = false
        expanded = false
        if (view != null && view.isAttachedToWindow) {
            val windows = view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            if (menu?.isAttachedToWindow == true) windows.removeViewImmediate(menu)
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
            setTextColor(Color.WHITE)
            background = surface(context, ACTION, 12, ACTION)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(4) }
            filterTouchesWhenObscured = true
            setOnClickListener { click() }
        }

    private fun updateControls() {
        reviewButton?.visibility = if (recordedClip?.isFile == true) View.VISIBLE else View.GONE
        trigger?.contentDescription = if (expanded) "Close TruthLens controls" else "Open TruthLens controls"
        trigger?.alpha = if (expanded) 1f else COLLAPSED_ALPHA
        trigger?.visibility = View.VISIBLE
        refreshPlacement?.invoke()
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
    private const val COLLAPSED_ALPHA = 0.4f
    private val TEAL = Color.rgb(88, 224, 199)
    private val INK = Color.rgb(14, 33, 40)
    private val ACTION = Color.rgb(34, 68, 77)
}
