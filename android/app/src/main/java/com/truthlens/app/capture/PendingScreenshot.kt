
package com.truthlens.app.capture

import android.graphics.Bitmap

internal object PendingScreenshot {
    private var bitmap: Bitmap? = null

    @Synchronized
    fun put(image: Bitmap) {
        bitmap = image
    }

    @Synchronized
    fun take(): Bitmap? {
        val image = bitmap
        bitmap = null
        return image
    }

    @Synchronized
    fun clear() {
        bitmap = null
    }
}
