package com.truthlens.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.truthlens.app.api.ApiClient
import com.truthlens.app.api.VerifyOutcome
import com.truthlens.app.capture.CaptureOverlay
import com.truthlens.app.capture.CaptureService
import com.truthlens.app.ui.AssistantPreview
import com.truthlens.app.ui.AssistantLanguage
import kotlinx.coroutines.launch

/** Entry point for TruthLens settings and optional debug tools. */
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
                        HomeScreen(
                            enableOverlay = ::enableCapture,
                            disableOverlay = ::disableCapture,
                            onOpenPreview = { previewOpen = true },
                        )
                    }
                }
            }
        }
    }

    private fun enableCapture() {
        if (!Settings.canDrawOverlays(this)) {
            CaptureOverlay.message(this, "Allow TruthLens, then return and tap Enable floating button.")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }

        CaptureOverlay.enable(applicationContext)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun disableCapture() {
        CaptureOverlay.disable()
        stopService(Intent(this, CaptureService::class.java))
    }
}

@Composable
private fun HomeScreen(
    enableOverlay: () -> Unit,
    disableOverlay: () -> Unit,
    onOpenPreview: () -> Unit,
) {
    val context = LocalContext.current
    val preferences = remember(context) { AssistantLanguage.preferences(context) }
    var language by remember { mutableStateOf(AssistantLanguage.fromCode(preferences.getString("language", null))) }
    var developerToolsOpen by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("TruthLens", style = MaterialTheme.typography.headlineSmall)
        Text("Tap the floating eye to check your screen or ask a question. Drag it to move it.")
        Button(onClick = enableOverlay) { Text("Enable floating button") }
        OutlinedButton(onClick = disableOverlay) { Text("Stop capture and hide button") }

        Text("Assistant language", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistantLanguage.entries.forEach { option ->
                FilterChip(
                    selected = language == option,
                    onClick = {
                        language = option
                        preferences.edit().putString("language", option.apiCode).apply()
                    },
                    label = { Text(option.text("English", "普通话")) },
                )
            }
        }
        OutlinedButton(onClick = { CaptureOverlay.startRecording(context.applicationContext) }) {
            Text("Record screen")
        }
        if (CaptureOverlay.hasRecordedClip) {
            OutlinedButton(onClick = { CaptureOverlay.reviewClip(context.applicationContext) }) {
                Text("Review clip")
            }
        }
        if (BuildConfig.DEBUG) {
            OutlinedButton(onClick = { developerToolsOpen = !developerToolsOpen }) {
                Text(if (developerToolsOpen) "Hide developer tools" else "Developer tools")
            }
            if (developerToolsOpen) {
                OutlinedButton(onClick = onOpenPreview) { Text("Assistant preview") }
                BackendTestScreen()
            }
        }
    }
}

@Composable
private fun BackendTestScreen() {
    val scope = rememberCoroutineScope()
    var transcript by remember { mutableStateOf("Is this a scam?") }
    var language by remember { mutableStateOf("en") }
    var output by remember { mutableStateOf("Backend: ${BuildConfig.API_BASE_URL}") }
    var busy by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Backend test", style = MaterialTheme.typography.headlineSmall)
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
