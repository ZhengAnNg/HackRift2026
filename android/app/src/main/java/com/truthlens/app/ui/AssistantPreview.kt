package com.truthlens.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun AssistantPreview(onExit: () -> Unit) {
    var open by remember { mutableStateOf(true) }
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Assistant preview. Screen capture and verification are disconnected.")
        if (open) {
            AssistantPanel(
                verify = { question ->
                    delay(400)
                    previewResult(question)
                },
                onClose = { open = false },
            )
        } else {
            Button(onClick = { open = true }) { Text("Open assistant") }
            Button(onClick = onExit) { Text("Back to backend test") }
        }
    }
}

private fun previewResult(question: String?) = VerificationResult(
    verdict = Verdict.UNVERIFIED,
    explanation = if (question == null) "Preview only. No screenshot was captured."
        else "Preview only. Recognized question: “$question”",
    recommendation = "",
    spokenResponse = "This is a preview. No verification was performed.",
)
