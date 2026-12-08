package com.truthlens.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.truthlens.app.api.Source
import com.truthlens.app.api.VerifyOutcome
import com.truthlens.app.api.VerifyResponse
import kotlinx.coroutines.delay

@Composable
internal fun AssistantPreview(onExit: () -> Unit) {
    var open by remember { mutableStateOf(true) }
    var scenario by remember { mutableStateOf(PreviewScenario.NO_EVIDENCE) }
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Assistant preview uses sample responses.")
        if (open) {
            PreviewScenarioPicker(scenario, onSelect = { scenario = it })
            key(scenario) {
                var showSampleError by remember { mutableStateOf(scenario == PreviewScenario.RETRY) }
                AssistantPanel(
                    verify = { question, languageCode ->
                        val language = AssistantLanguage.fromCode(languageCode)
                        delay(400)
                        if (showSampleError) {
                            showSampleError = false
                            VerifyOutcome.Failed(
                                "NETWORK",
                                language.text("Sample connection error. Try again.", "模拟连接错误，请重试。"),
                                true,
                            )
                        } else {
                            VerifyOutcome.Ok(previewResult(scenario, question, language))
                        }
                    },
                    onClose = { open = false },
                )
            }
        } else {
            Button(onClick = { open = true }) { Text("Open assistant") }
            Button(onClick = onExit) { Text("Back to backend test") }
        }
    }
}

private enum class PreviewScenario(val label: String) {
    NO_EVIDENCE("No evidence"),
    WITH_EVIDENCE("Evidence link"),
    CLARIFICATION("Clarification"),
    RETRY("Error and retry"),
}

@Composable
private fun PreviewScenarioPicker(scenario: PreviewScenario, onSelect: (PreviewScenario) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text("Sample: ${scenario.label}") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            PreviewScenario.entries.forEach { option ->
                DropdownMenuItem(text = { Text(option.label) }, onClick = {
                    expanded = false
                    onSelect(option)
                })
            }
        }
    }
}

private fun previewResult(
    scenario: PreviewScenario,
    question: String?,
    language: AssistantLanguage,
): VerifyResponse {
    val sample = VerifyResponse(
        outcome = "VERDICT",
        verdict = "UNVERIFIED",
        summary = language.text("No verification was performed.", "未进行实际核实。"),
        explanation = if (question == null) language.text("No screenshot was captured.", "未截取屏幕画面。")
            else language.text("Recognized question: “$question”", "识别到的问题：“$question”"),
        recommendation = "",
        spoken_response = language.text("This is a preview. No verification was performed.", "这是预览，未进行实际核实。"),
        language = language.apiCode,
        request_id = "preview",
        latency_ms = 0,
    )
    return when (scenario) {
        PreviewScenario.WITH_EVIDENCE -> sample.copy(
            verdict = "POTENTIAL_SCAM",
            summary = language.text("The sample message asks for bank details.", "示例消息要求提供银行账户信息。"),
            explanation = language.text(
                "The sample claims you won a prize and asks you to follow a link.",
                "示例消息声称你中奖了，并要求你点击链接。",
            ),
            recommendation = language.text(
                "Avoid entering bank details through links in unexpected messages.",
                "不要通过陌生消息中的链接输入银行账户信息。",
            ),
            spoken_response = language.text(
                "This sample message has signs of a scam. Avoid sharing bank details.",
                "这条示例消息有诈骗迹象。请勿透露银行账户信息。",
            ),
            indicators = listOf(language.text("Unexpected prize", "意外中奖"), language.text("Requests bank details", "索取银行账户信息")),
            sources = listOf(Source(language.text("Example link for testing", "用于测试的示例链接"), "https://example.com", "example.com")),
        )
        PreviewScenario.CLARIFICATION -> sample.copy(
            outcome = "CLARIFICATION",
            verdict = null,
            summary = language.text("The sample contains two claims.", "示例中有两项说法。"),
            clarification_question = language.text("Which claim should I check?", "你想核实哪一项说法？"),
            spoken_response = language.text("Which claim should I check?", "你想核实哪一项说法？"),
        )
        PreviewScenario.NO_EVIDENCE, PreviewScenario.RETRY -> sample
    }
}
