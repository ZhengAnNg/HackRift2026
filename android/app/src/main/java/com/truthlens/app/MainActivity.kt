package com.truthlens.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.truthlens.app.api.ApiClient
import com.truthlens.app.api.VerifyOutcome
import com.truthlens.app.ui.AssistantPreview
import kotlinx.coroutines.launch

/**
 * Backend test screen (Member 4). Proves the phone can reach the backend before
 * Member 1's capture and Member 3's overlay are ready. Replace or move behind a
 * debug menu once the real panel exists.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    var previewOpen by remember { mutableStateOf(false) }
                    BackHandler(previewOpen) { previewOpen = false }
                    if (previewOpen) {
                        AssistantPreview(onExit = { previewOpen = false })
                    } else {
                        BackendTestScreen(onOpenPreview = { previewOpen = true })
                    }
                }
            }
        }
    }
}

@Composable
private fun BackendTestScreen(onOpenPreview: () -> Unit) {
    val scope = rememberCoroutineScope()
    var transcript by remember { mutableStateOf("Is this a scam?") }
    var language by remember { mutableStateOf("en") }
    var output by remember { mutableStateOf("Backend: ${BuildConfig.API_BASE_URL}") }
    var busy by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("TruthLens backend test", style = MaterialTheme.typography.headlineSmall)
        if (BuildConfig.DEBUG) {
            OutlinedButton(enabled = !busy, onClick = onOpenPreview) { Text("Assistant preview") }
        }
        OutlinedTextField(transcript, { transcript = it }, label = { Text("Question (transcript)") },
            modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(language == "en", { language = "en" }, label = { Text("English") })
            FilterChip(language == "zh", { language = "zh" }, label = { Text("中文") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    output = ApiClient.health().fold({ "Health OK: $it" }, { "Health FAILED: ${it.message}" })
                    busy = false
                }
            }) { Text("Check health") }
            Button(enabled = !busy, onClick = {
                busy = true
                output = "Checking..."
                scope.launch {
                    output = when (val o = ApiClient.verify(sampleBitmap(), transcript, language)) {
                        is VerifyOutcome.Ok -> with(o.result) {
                            if (needsClarification) "QUESTION: $clarification_question\n\n($latency_ms ms, id $request_id)"
                            else "$verdict: $summary\n\n$explanation\n\nDo: $recommendation\n\n" +
                                (if (indicators.isNotEmpty()) "Red flags: ${indicators.joinToString()}\n\n" else "") +
                                "Say: $spoken_response\n\n" +
                                sources.joinToString("\n") { "- ${it.title}: ${it.url}" } +
                                "\n\n($latency_ms ms, id $request_id)"
                        }
                        is VerifyOutcome.Failed -> "Error ${o.code}: ${o.userMessage}"
                    }
                    busy = false
                }
            }) { Text("Test verify") }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(output)
    }
}

/** Fake "screenshot" so the upload path can be tested without MediaProjection. */
private fun sampleBitmap(): Bitmap {
    val bmp = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(Color.WHITE)
    val p = Paint().apply { color = Color.BLACK; textSize = 40f; isAntiAlias = true }
    listOf("Congratulations!", "You won a \$500 voucher.", "Click bit.ly/xyz and enter", "your bank details now.")
        .forEachIndexed { i, line -> c.drawText(line, 40f, 200f + i * 60f, p) }
    return bmp
}
