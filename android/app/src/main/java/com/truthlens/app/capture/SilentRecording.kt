package com.truthlens.app.capture

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import kotlin.math.roundToInt
import java.io.File

internal class SilentRecording private constructor(
    val file: File,
    val recorder: MediaRecorder,
    val width: Int,
    val height: Int,
) {
    private var started = false

    fun start() {
        recorder.start()
        started = true
    }

    fun finish(keep: Boolean): File? {
        val finalized = try {
            if (started) recorder.stop()
            started && keep
        } catch (_: RuntimeException) {
            false
        } finally {
            recorder.release()
        }
        if (finalized && file.length() in 1..MAX_UPLOAD_BYTES) return file
        file.delete()
        return null
    }

    companion object {
        private const val MAX_UPLOAD_BYTES = 10L * 1024 * 1024
        const val DURATION_MS = 30_000L

        @Suppress("DEPRECATION")
        fun prepare(context: Context, sourceWidth: Int, sourceHeight: Int): SilentRecording {
            val scale = minOf(1.0, 1280.0 / maxOf(sourceWidth, sourceHeight))
            val width = (sourceWidth * scale / 2).roundToInt().coerceAtLeast(1) * 2
            val height = (sourceHeight * scale / 2).roundToInt().coerceAtLeast(1) * 2
            val directory = File(context.cacheDir, "screen-recordings").apply { mkdirs() }
            val file = File.createTempFile("clip-", ".mp4", directory)
            val recorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
            try {
                recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setOutputFile(file.absolutePath)
                recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                recorder.setVideoSize(width, height)
                recorder.setVideoFrameRate(24)
                recorder.setVideoEncodingBitRate(1_600_000)
                recorder.prepare()
                directory.listFiles()?.filter { it != file }?.forEach { it.delete() }
                return SilentRecording(file, recorder, width, height)
            } catch (e: Exception) {
                recorder.release()
                file.delete()
                throw e
            }
        }
    }
}
