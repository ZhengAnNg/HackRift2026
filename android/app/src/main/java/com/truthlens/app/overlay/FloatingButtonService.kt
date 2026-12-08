package com.truthlens.app.overlay

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Member 1 + 3 (HAC-4). Draggable floating button via WindowManager (TYPE_APPLICATION_OVERLAY).
 * TODO: check Settings.canDrawOverlays(), persist position, snap to edges if time allows,
 * hide during capture, expand into the panel (Ask by Voice, Check Screen, Language, Close),
 * provide a disable control.
 */
class FloatingButtonService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
