package com.truthlens.app.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.WindowManager
import com.truthlens.app.capture.CaptureOverlay

internal class FloatingButtonService : Service() {
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacksAndMessages(null)
        if (intent?.action == ACTION_HIDE) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Floating button", NotificationManager.IMPORTANCE_LOW)
        )
        val hideButton = PendingIntent.getService(
            this,
            0,
            Intent(this, FloatingButtonService::class.java).setAction(ACTION_HIDE),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("SusCheck floating button is on")
            .setContentText("Use the floating eye over other apps.")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Hide button", hideButton).build())
            .build()
        startForeground(NOTIFICATION_ID, notification)

        if (intent == null) {
            recoverOverlay(startId, RECOVERY_CHECKS)
            return START_STICKY
        }

        if (!CaptureOverlay.enable(applicationContext)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun recoverOverlay(startId: Int, remainingChecks: Int) {
        handler.postDelayed({
            if (!Settings.canDrawOverlays(this)) {
                stopSelf(startId)
                return@postDelayed
            }
            // Some launchers remove the window after the view reports that it attached.
            val ready = CaptureOverlay.isReadyAfterServiceRestart(refreshWindow = remainingChecks == 2)
            if (remainingChecks > 1) {
                if (!ready) {
                    CaptureOverlay.disable()
                    CaptureOverlay.enable(recoveryWindowContext())
                }
                recoverOverlay(startId, remainingChecks - 1)
            } else if (!ready) {
                Log.w("TruthLensOverlay", "Floating button did not become visible after service restart")
                stopSelf(startId)
            }
        }, RECOVERY_INTERVAL_MS)
    }

    private fun recoveryWindowContext(): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            if (display != null) {
                return createDisplayContext(display)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            }
        }
        return applicationContext
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        CaptureOverlay.disable()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "truthlens_floating_button"
        private const val NOTIFICATION_ID = 2
        private const val ACTION_HIDE = "com.truthlens.app.action.HIDE_FLOATING_BUTTON"
        private const val RESTORE_AFTER_RESTART = "restore_after_restart"
        private const val RECOVERY_INTERVAL_MS = 750L
        private const val RECOVERY_CHECKS = 5

        fun shouldRestoreAfterRestart(context: Context): Boolean =
            context.getSharedPreferences("floating_button", Context.MODE_PRIVATE)
                .getBoolean(RESTORE_AFTER_RESTART, false)

        fun setRestoreAfterRestart(context: Context, enabled: Boolean) {
            context.getSharedPreferences("floating_button", Context.MODE_PRIVATE)
                .edit().putBoolean(RESTORE_AFTER_RESTART, enabled).apply()
        }
    }
}
