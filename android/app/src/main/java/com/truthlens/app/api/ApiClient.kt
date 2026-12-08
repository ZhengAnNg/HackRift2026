package com.truthlens.app.api

import android.graphics.Bitmap
import com.truthlens.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Single entry point to the backend. Usage (from a coroutine):
 *   val outcome = ApiClient.verify(bitmap, transcript = "Is this fake?", language = "en")
 */
object ApiClient {
    private const val MAX_VIDEO_BYTES = 10 * 1024 * 1024
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
    private val videoHttp = http.newBuilder().readTimeout(75, TimeUnit.SECONDS).build()

    private val base get() = BuildConfig.API_BASE_URL.trimEnd('/')

    suspend fun health(): Result<HealthResponse> = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url("$base/health").build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                json.decodeFromString(HealthResponse.serializer(), r.body!!.string())
            }
        }
    }

    suspend fun verify(bitmap: Bitmap, transcript: String?, language: String = "en"): VerifyOutcome =
        withContext(Dispatchers.IO) {
            var jpeg = encodeJpeg(bitmap, maxSide = 1280, quality = 80)
            var outcome = post(jpeg, transcript, language)
            // One automatic retry with a smaller image if the server says it's too large.
            if (outcome is VerifyOutcome.Failed && outcome.code == "IMAGE_TOO_LARGE") {
                jpeg = encodeJpeg(bitmap, maxSide = 960, quality = 60)
                outcome = post(jpeg, transcript, language)
            }
            outcome
        }

    suspend fun verifyVideo(openVideo: () -> InputStream?): VerifyOutcome =
        withContext(Dispatchers.IO) {
            val bytes = try {
                val stream = openVideo() ?: return@withContext mapError("VIDEO_READ")
                stream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count == -1) break
                        if (output.size() + count > MAX_VIDEO_BYTES) {
                            return@withContext mapError("VIDEO_TOO_LARGE")
                        }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
            } catch (_: IOException) {
                return@withContext mapError("VIDEO_READ")
            } catch (_: SecurityException) {
                return@withContext mapError("VIDEO_READ")
            }
            val req = Request.Builder()
                .url("$base/api/verify/video")
                .header("X-App-Key", BuildConfig.APP_KEY)
                .post(bytes.toRequestBody("video/mp4".toMediaType()))
                .build()
            execute(videoHttp, req)
        }

    private suspend fun post(jpeg: ByteArray, transcript: String?, language: String): VerifyOutcome {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("image", "screen.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))
            .addFormDataPart("language", language)
            .apply { if (!transcript.isNullOrBlank()) addFormDataPart("transcript", transcript.take(500)) }
            .build()
        val req = Request.Builder()
            .url("$base/api/verify")
            .header("X-App-Key", BuildConfig.APP_KEY)
            .post(body)
            .build()
        return execute(http, req)
    }

    private suspend fun execute(client: OkHttpClient, req: Request): VerifyOutcome =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(req)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resume(mapError("NETWORK"))
                }

                override fun onResponse(call: Call, response: Response) {
                    val outcome = try {
                        response.use(::readResponse)
                    } catch (_: IOException) {
                        mapError("NETWORK")
                    } catch (_: kotlinx.serialization.SerializationException) {
                        mapError("BAD_RESPONSE")
                    }
                    continuation.resume(outcome)
                }
            })
        }

    private fun readResponse(r: Response): VerifyOutcome {
        val text = r.body?.string().orEmpty()
        return if (r.isSuccessful) {
            VerifyOutcome.Ok(json.decodeFromString(VerifyResponse.serializer(), text))
        } else {
            val error = runCatching { json.decodeFromString(ErrorEnvelope.serializer(), text).error }.getOrNull()
            mapError(error?.code ?: "HTTP_${r.code}", error?.retryable)
        }
    }

    private fun mapError(code: String, serverRetryable: Boolean? = null): VerifyOutcome.Failed = when (code) {
        "VERIFIER_UNAVAILABLE", "VERIFIER_TIMEOUT" ->
            VerifyOutcome.Failed(code, "Fact-check is busy. Please try again.", canRetry = true)
        "NETWORK" -> VerifyOutcome.Failed(
            code, "Couldn’t reach the TruthLens server. Check the server connection and try again.",
            canRetry = true,
        )
        "UNAUTHORIZED" -> VerifyOutcome.Failed(code, "App not set up. Check the app key.", canRetry = false)
        "UNSUPPORTED_VIDEO", "VIDEO_TOO_LARGE" ->
            VerifyOutcome.Failed(code, "Share an MP4 video no larger than 10 MiB.", canRetry = false)
        "VIDEO_READ" -> VerifyOutcome.Failed(code, "Couldn't read the video. Try sharing it again.", canRetry = false)
        "UNSUPPORTED_IMAGE", "IMAGE_TOO_LARGE" ->
            VerifyOutcome.Failed(code, "Couldn't read the screen.", canRetry = true)
        else -> VerifyOutcome.Failed(code, "Something went wrong. Please try again.", canRetry = serverRetryable ?: true)
    }

    private fun encodeJpeg(src: Bitmap, maxSide: Int, quality: Int): ByteArray {
        val scale = maxSide.toFloat() / maxOf(src.width, src.height)
        val bmp = if (scale < 1f)
            Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true)
        else src
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (bmp !== src) bmp.recycle()
            out.toByteArray()
        }
    }
}
