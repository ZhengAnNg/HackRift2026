package com.truthlens.app.api

import kotlinx.serialization.Serializable

// Mirrors API contract v1.0. Add fields only; never rename.

@Serializable
data class Source(val title: String, val url: String, val publisher: String? = null)

@Serializable
data class VerifyResponse(
    val outcome: String, // VERDICT | CLARIFICATION
    val verdict: String? = null, // SUPPORTED | MISLEADING | UNVERIFIED | POTENTIAL_SCAM; null if CLARIFICATION
    val claim: String? = null,
    val summary: String,
    val explanation: String,
    val recommendation: String,
    val spoken_response: String,
    val indicators: List<String> = emptyList(),
    val sources: List<Source> = emptyList(),
    val clarification_question: String? = null,
    val language: String,
    val request_id: String,
    val latency_ms: Int,
) {
    val needsClarification get() = outcome == "CLARIFICATION"
}

@Serializable
data class HealthResponse(val status: String, val version: String, val verifier: String)

@Serializable
data class ErrorBody(
    val code: String,
    val message: String,
    val retryable: Boolean = false,
    val request_id: String? = null,
)

@Serializable
data class ErrorEnvelope(val error: ErrorBody)

/** What the UI (Member 3) switches on. */
sealed interface VerifyOutcome {
    data class Ok(val result: VerifyResponse) : VerifyOutcome
    /** code is the contract error code, or NETWORK / BAD_RESPONSE for client-side failures. */
    data class Failed(val code: String, val userMessage: String, val canRetry: Boolean) : VerifyOutcome
}
