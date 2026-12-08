package com.truthlens.app.ui

import com.truthlens.app.api.VerifyResponse

/**
 * Member 3 (HAC-4, HAC-5, HAC-8). Panel/result states shared by overlay and voice code.
 * Results overlay: large text, verdict icon + word (understandable without colour),
 * Replay, View evidence, Close.
 */
sealed interface UiState {
    data object Idle : UiState
    data object Listening : UiState
    data object Capturing : UiState
    data object Verifying : UiState
    data class Result(val response: VerifyResponse) : UiState // VERDICT or CLARIFICATION
    data object Speaking : UiState
    data class Error(val message: String, val canRetry: Boolean) : UiState
}
