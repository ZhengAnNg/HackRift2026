package com.truthlens.app.capture

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Member 1 (HAC-3). Foreground service of type mediaProjection.
 * TODO: startForeground() with a notification that has a Stop action, obtain MediaProjection from the
 * consent Intent, capture ONE frame per request via ImageReader + VirtualDisplay, hand the Bitmap to
 * ApiClient.verify(), handle denied/revoked consent (MediaProjection.Callback.onStop) and
 * protected (black) frames. No continuous capture or upload.
 */
class CaptureService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
