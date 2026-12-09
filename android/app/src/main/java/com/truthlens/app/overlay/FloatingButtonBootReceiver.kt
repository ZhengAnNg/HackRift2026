package com.truthlens.app.overlay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log

class FloatingButtonBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED ||
            !FloatingButtonService.shouldRestoreAfterRestart(context) ||
            !Settings.canDrawOverlays(context)
        ) return

        try {
            context.startForegroundService(Intent(context, FloatingButtonService::class.java))
        } catch (error: IllegalStateException) {
            Log.w("FloatingButtonBoot", "Android blocked floating button restoration", error)
        }
    }
}
