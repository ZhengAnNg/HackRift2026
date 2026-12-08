package com.truthlens.app.capture

import android.content.ContentResolver
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.truthlens.app.api.ApiClient
import com.truthlens.app.api.VerifyOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class SharedVideoActivity : ComponentActivity() {
    private var status by mutableStateOf("Reading the shared video…")
    private var ready by mutableStateOf(false)
    private var checking by mutableStateOf(false)
    private var outcome by mutableStateOf<VerifyOutcome?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val video = sharedVideoUri(intent)
        val recordedHere = video?.authority == "$packageName.recordings"
        setContent {
            MaterialTheme {
                Column(
                    modifier = Modifier.fillMaxSize().safeDrawingPadding()
                        .verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(if (recordedHere) "Screen recording" else "Shared video",
                        style = MaterialTheme.typography.headlineSmall)
                    Text(status)
                    if (ready && video != null) {
                        Text(if (recordedHere) "Checking sends this silent recording to Gemini."
                            else "Checking sends the original MP4, including its audio, to Gemini. Up to 10 MiB.")
                        Button(enabled = !checking, onClick = { checkVideo(video) }) {
                            Text(if (checking) "Checking…" else "Check video")
                        }
                    }
                    when (val result = outcome) {
                        is VerifyOutcome.Ok -> with(result.result) {
                            val links = LocalUriHandler.current
                            Text(summary, style = MaterialTheme.typography.titleLarge)
                            claim?.let { Text(it) }
                            Text(explanation)
                            Text(clarification_question ?: recommendation)
                            sources.forEach { source ->
                                TextButton(onClick = {
                                    try {
                                        links.openUri(source.url)
                                    } catch (_: IllegalArgumentException) {
                                        status = "Couldn't open the source link."
                                    }
                                }) { Text(source.title) }
                            }
                        }
                        is VerifyOutcome.Failed -> Text(result.userMessage)
                        null -> Unit
                    }
                    Button(onClick = { finish() }) { Text("Done") }
                }
            }
        }

        if (video == null) {
            status = "Share a video file from the source app. Video links cannot be opened here."
            return
        }
        lifecycleScope.launch {
            val inspection = withContext(Dispatchers.IO) { inspect(video) }
            status = if (recordedHere && inspection.readable) "Silent recording ready to check."
                else inspection.message
            ready = inspection.readable
        }
    }

    private fun checkVideo(video: Uri) {
        if (checking) return
        checking = true
        outcome = null
        lifecycleScope.launch {
            try {
                outcome = ApiClient.verifyVideo { contentResolver.openInputStream(video) }
            } finally {
                checking = false
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun sharedVideoUri(incoming: Intent): Uri? {
        if (incoming.action != Intent.ACTION_SEND || incoming.type?.startsWith("video/") != true) {
            return null
        }
        val stream = try {
            incoming.extras?.get(Intent.EXTRA_STREAM) as? Uri
                ?: incoming.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
        } catch (_: RuntimeException) {
            return null
        }
        return stream?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
    }

    private data class Inspection(val message: String, val readable: Boolean = false)

    private fun inspect(video: Uri): Inspection {
        val extractor = MediaExtractor()
        return try {
            contentResolver.openAssetFileDescriptor(video, "r")?.use { descriptor ->
                extractor.setDataSource(descriptor)
            } ?: return Inspection("Couldn't open the shared video. Try sharing it again.")

            val trackTypes = (0 until extractor.trackCount).mapNotNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
            }
            when {
                trackTypes.none { it.startsWith("video/") } ->
                    Inspection("This file has no readable video track.")
                trackTypes.none { it.startsWith("audio/") } ->
                    Inspection("Video received. The original file has no audio track.", readable = true)
                else -> Inspection("Video received with its original audio track.", readable = true)
            }
        } catch (_: IOException) {
            Inspection("Couldn't read the shared video. Try sharing the original video file again.")
        } catch (_: RuntimeException) {
            Inspection("Couldn't open the shared video. Check that the source app shared a playable file.")
        } finally {
            extractor.release()
        }
    }
}
