package com.truthlens.app.capture

import java.nio.ByteBuffer

internal object NativeFrame {
    init {
        System.loadLibrary("truthlens_capture")
    }

    external fun copyVisibleRgba(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): ByteArray?
}
