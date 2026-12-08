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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.truthlens.app.api.VerifyOutcome
import com.truthlens.app.api.VerifyResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * The host supplies capture and verification. A null question means a direct screen check.
 * Pass the language code through to ApiClient.verify.
 * Remove the panel from composition when collapsing the overlay.
 */
@Composable
fun AssistantPanel(
    verify: suspend (question: String?, language: String) -> VerifyOutcome,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    listenInForeground: (suspend (String) -> Result<String>)? = null,
    compact: Boolean = false,
) {
    val context = LocalContext.current
    val preferences = remember(context) { AssistantLanguage.preferences(context) }
    var language by remember(preferences) {
        mutableStateOf(AssistantLanguage.fromCode(preferences.getString("language", null)))
    }
    var languageMenuOpen by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val currentVerify by rememberUpdatedState(verify)
    var listening by remember { mutableStateOf(false) }
    var processing by remember { mutableStateOf(false) }
    var speaking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<VerifyResponse?>(null) }
    var retryQuestion by remember { mutableStateOf<String?>(null) }
    var canRetry by remember { mutableStateOf(false) }
    var showEvidence by remember { mutableStateOf(false) }
    var verification by remember { mutableStateOf<Job?>(null) }
    var voiceRequest by remember { mutableStateOf<Job?>(null) }
    val recognizer = remember(context) { QuestionRecognizer(context) }
    val audio = remember(context) { SpokenAnswer(context, { speaking = it }, { error = it }) }

    DisposableEffect(recognizer, audio) {
        onDispose {
            recognizer.cancel()
            audio.close()
        }
    }

    DisposableEffect(lifecycle, recognizer, audio) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                recognizer.cancel()
                voiceRequest?.cancel()
                listening = false
                audio.stop()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    fun checkScreen(question: String?) {
        if (processing) return
        recognizer.cancel()
        listening = false
        error = null
        canRetry = false
        retryQuestion = question
        processing = true
        verification = scope.launch {
            try {
                val outcome = currentVerify(question, language.apiCode)
                ensureActive()
                when (outcome) {
                    is VerifyOutcome.Ok -> {
                        val answer = outcome.result
                        result = answer
                        showEvidence = false
                        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                            audio.speak(answer.audioText(), AssistantLanguage.fromCode(answer.language))
                        }
                    }
                    is VerifyOutcome.Failed -> {
                        error = outcome.userMessage
                        canRetry = outcome.canRetry
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = language.text("TruthLens couldn’t check the screen. Please try again.",
                    "TruthLens 无法检查屏幕。请重试。")
                canRetry = true
            } finally {
                processing = false
            }
        }
    }

    fun listen() {
        if (listening || processing || result != null) return
        error = null
        listening = true
        if (listenInForeground == null) {
            recognizer.listen(language, ::checkScreen) {
                listening = false
                error = it
            }
        } else {
            voiceRequest = scope.launch {
                try {
                    listenInForeground(language.apiCode).fold(::checkScreen) {
                        error = it.message
                    }
                } finally {
                    listening = false
                }
            }
        }
    }

    val onMicrophonePermission: (Boolean) -> Unit = { granted ->
        if (granted) listen()
        else error = language.text("Microphone access is off. You can still use Check screen.",
            "未开启麦克风权限。你仍然可以直接检查屏幕。")
    }
    val microphonePermission = if (listenInForeground == null) {
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), onMicrophonePermission)
    } else null

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(if (compact) 12.dp else 24.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
    ) {
        if (!compact) {
            Text("TruthLens", style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.semantics { heading() })
            OutlinedButton(
                onClick = { languageMenuOpen = true },
                enabled = !listening && !processing,
            ) {
                Text(language.text("Language · English", "语言 · 普通话"))
            }
        }
        if (!compact && languageMenuOpen) {
            Column {
                AssistantLanguage.entries.forEach { option ->
                    PanelButton(option.text("English", "普通话")) {
                        languageMenuOpen = false
                        if (option != language) {
                            audio.stop()
                            result = null
                            error = null
                            canRetry = false
                            language = option
                            preferences.edit().putString("language", option.apiCode).apply()
                        }
                    }
                }
            }
        }

        val status = when {
            listening -> language.text("Listening…", "正在聆听…")
            processing -> language.text("Checking the screen…", "正在检查屏幕…")
            speaking -> language.text("Speaking…", "正在朗读…")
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
            if (!compact && (listening || processing)) {
                PanelButton(language.text("Cancel", "取消")) {
                    recognizer.cancel()
                    verification?.cancel()
                    listening = false
                }
            } else if (!listening && !processing) {
                if (!compact && canRetry) {
                    PanelButton(language.text("Retry", "重试")) { checkScreen(retryQuestion) }
                }
                if (compact) PanelButton(language.text("Check screen", "检查屏幕")) { checkScreen(null) }
                PanelButton(language.text("Ask by voice", "语音提问")) {
                    if (listenInForeground != null ||
                        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED
                    ) listen()
                    else microphonePermission?.launch(Manifest.permission.RECORD_AUDIO)
                }
                if (!compact) PanelButton(language.text("Check screen", "检查屏幕")) { checkScreen(null) }
            }
        } else {
            val (symbol, label) = answer.verdictHeading()
            Text("$symbol  $label",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics {
                    heading()
                    liveRegion = LiveRegionMode.Polite
                })
            if (answer.needsClarification) {
                Text(answer.clarification_question.orEmpty().ifBlank { answer.summary },
                    style = MaterialTheme.typography.bodyLarge)
                PanelButton(language.text("Ask again", "重新提问")) {
                    audio.stop()
                    error = null
                    result = null
                }
            } else {
                if (answer.summary.isNotBlank() && answer.summary != label) {
                    Text(answer.summary, style = MaterialTheme.typography.titleLarge)
                }
                if (answer.explanation.isNotBlank() && answer.explanation != answer.summary) {
                    Text(answer.explanation, style = MaterialTheme.typography.bodyLarge)
                }
                answer.indicators.filter { it.isNotBlank() }.forEach {
                    Text("• $it", style = MaterialTheme.typography.bodyLarge)
                }
                if (answer.recommendation.isNotBlank()) {
                    Text(language.text("What to do", "建议做法"), style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() })
                    Text(answer.recommendation, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (speaking) {
                PanelButton(language.text("Stop audio", "停止朗读"), onClick = audio::stop)
            } else {
                PanelButton(language.text("Replay", "重播")) {
                    error = null
                    audio.speak(answer.audioText(), AssistantLanguage.fromCode(answer.language))
                }
            }

            if (!answer.needsClarification) {
                val evidenceLabel = if (showEvidence) language.text("Hide evidence", "隐藏证据")
                    else language.text("View evidence", "查看证据")
                PanelButton(evidenceLabel) {
                    showEvidence = !showEvidence
                }
            }
            if (showEvidence) {
                val links = answer.sources.mapNotNull { source ->
                    val uri = Uri.parse(source.url)
                    if ((uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()) {
                        source to uri
                    } else null
                }
                if (links.isEmpty()) {
                    Text(language.text("No evidence links are available for this result.", "此结果没有可用的证据链接。"))
                }
                links.forEach { (source, uri) ->
                    val title = source.title.ifBlank { uri.host.orEmpty() }
                    val publisher = source.publisher?.takeIf { it.isNotBlank() && it != title }
                    PanelButton(if (publisher == null) title else "$title · $publisher") {
                        audio.stop()
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, uri)
                                .addCategory(Intent.CATEGORY_BROWSABLE)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: ActivityNotFoundException) {
                            error = language.text("No browser is available to open this source.",
                                "没有可用的浏览器打开此证据链接。")
                        }
                    }
                }
            }
        }

        if (!compact) OutlinedButton(
            onClick = {
                recognizer.cancel()
                verification?.cancel()
                audio.stop()
                onClose()
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) {
            Text(language.text("Close", "关闭"), style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun VerifyResponse.verdictHeading(): Pair<String, String> {
    val language = AssistantLanguage.fromCode(this.language)
    return when {
        needsClarification -> "?" to language.text("More information needed", "需要更多信息")
        verdict == "SUPPORTED" -> "✓" to language.text("Supported", "有证据支持")
        verdict == "MISLEADING" -> "!" to language.text("Misleading", "有误导性")
        verdict == "POTENTIAL_SCAM" -> "!" to language.text("Potential scam", "可能是诈骗")
        else -> "?" to language.text("Unverified", "尚未证实")
    }
}

private fun VerifyResponse.audioText(): String =
    spoken_response.ifBlank { clarification_question.orEmpty().ifBlank { summary } }

@Composable
private fun PanelButton(text: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}
