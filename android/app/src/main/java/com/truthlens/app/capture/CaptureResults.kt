
package com.truthlens.app.capture

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper

internal object CaptureResultBus {

    private val mainHandler = Handler(Looper.getMainLooper())

    private var listener: ((Bitmap?, String) -> Unit)? = null

    @Synchronized
    fun register(callback: (Bitmap?, String) -> Unit) {
        listener = callback
    }

    @Synchronized
    fun unregister() {
        listener = null
    }

    fun deliver(bitmap: Bitmap?, status: String) {
        mainHandler.post {
            val callback = synchronized(this) {
                listener
            }

            callback?.invoke(bitmap, status)
        }
    }
}
