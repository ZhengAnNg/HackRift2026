package com.truthlens.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class EvidenceSource(val title: String, val url: String)

enum class Verdict(val label: String, val symbol: String) {
    SUPPORTED("Supported", "✓"),
    MISLEADING("Misleading", "!"),
    UNVERIFIED("Unverified", "?"),
    POTENTIAL_SCAM("Potential scam", "!"),
    NEEDS_CLARIFICATION("More information needed", "?")
}

data class VerificationResult(
    val verdict: Verdict,
    val explanation: String,
    val recommendation: String,
    val spokenResponse: String,
    val sources: List<EvidenceSource> = emptyList(),
)

/**
 * The host supplies capture and verification. A null question means a direct screen check.
 * Remove the panel from composition when collapsing the overlay.
 */
@Composable
fun AssistantPanel(
    verify: suspend (question: String?) -> VerificationResult,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var listening by remember { mutableStateOf(false) }
    var processing by remember { mutableStateOf(false) }
    var speaking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<VerificationResult?>(null) }
    var showEvidence by remember { mutableStateOf(false) }
    var verification by remember { mutableStateOf<Job?>(null) }
    val recognizer = remember(context) { QuestionRecognizer(context) }
    val audio = remember(context) { SpokenAnswer(context, { speaking = it }, { error = it }) }

    DisposableEffect(recognizer, audio) {
        onDispose {
            recognizer.cancel()
            audio.close()
        }
    }

    fun checkScreen(question: String?) {
        if (processing) return
        recognizer.cancel()
        listening = false
        error = null
        processing = true
        verification = scope.launch {
            try {
                val answer = verify(question)
                result = answer
                showEvidence = false
                audio.speak(answer.spokenResponse.ifBlank { answer.explanation })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "TruthLens couldn’t check the screen. Please try again."
            } finally {
                processing = false
            }
        }
    }

    fun listen() {
        error = null
        listening = true
        recognizer.listen(::checkScreen) {
            listening = false
            error = it
        }
    }

    val microphonePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) listen()
        else error = "Microphone access is off. You can still use Check screen."
    }

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("TruthLens", style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.semantics { heading() })

        val status = when {
            listening -> "Listening…"
            processing -> "Checking the screen…"
            speaking -> "Speaking…"
            else -> null
        }
        if (status != null) {
            Text(status, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }

        val answer = result
        if (answer == null) {
            if (listening || processing) {
                PanelButton("Cancel") {
                    recognizer.cancel()
                    verification?.cancel()
                    listening = false
                }
            } else {
                PanelButton("Ask by voice") {
                    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                    ) listen()
                    else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                }
                PanelButton("Check screen") { checkScreen(null) }
            }
        } else {
            Text("${answer.verdict.symbol}  ${answer.verdict.label}",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                })
            Text(answer.explanation, style = MaterialTheme.typography.bodyLarge)
            if (answer.recommendation.isNotBlank()) {
                Text(answer.recommendation, style = MaterialTheme.typography.bodyLarge)
            }
            if (speaking) {
                PanelButton("Stop audio", onClick = audio::stop)
            } else {
                PanelButton("Replay") {
                    error = null
                    audio.speak(answer.spokenResponse.ifBlank { answer.explanation })
                }
            }

            PanelButton(if (showEvidence) "Hide evidence" else "View evidence") {
                showEvidence = !showEvidence
            }
            if (showEvidence) {
                val links = answer.sources.mapNotNull { source ->
                    val uri = Uri.parse(source.url)
                    if ((uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()) {
                        source to uri
                    } else null
                }
                if (links.isEmpty()) Text("No evidence links are available for this result.")
                links.forEach { (source, uri) ->
                    PanelButton(source.title.ifBlank { uri.host.orEmpty() }) {
                        audio.stop()
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, uri)
                                .addCategory(Intent.CATEGORY_BROWSABLE)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: ActivityNotFoundException) {
                            error = "No browser is available to open this source."
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = {
                recognizer.cancel()
                verification?.cancel()
                audio.stop()
                onClose()
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            Text("Close", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun PanelButton(text: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}
