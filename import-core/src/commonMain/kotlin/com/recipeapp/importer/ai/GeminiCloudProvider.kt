package com.recipeapp.importer.ai

import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.Provenance
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.delay
import kotlin.coroutines.cancellation.CancellationException
import kotlin.io.encoding.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Gemini REST (`generateContent`) provider. The caller supplies the [HttpClient] and API key.
 *
 * Transient statuses (429, 500, 502, 503, 504) are retried up to [MAX_RETRIES] times. [retryDelay] receives the
 * 1-based retry number and the `Retry-After` header in seconds (if present); tests inject a no-op.
 */
class GeminiCloudProvider(
    private val apiKey: String,
    private val model: String,
    private val http: HttpClient,
    private val retryDelay: suspend (attempt: Int, retryAfterSeconds: Long?) -> Unit = ::defaultRetryDelay,
) : RecipeAiProvider {

    override fun capabilities() = AiCapabilities(isCloud = true, text = true, images = true, video = true)

    override suspend fun fromText(text: String, sourceUrl: String?): AiResult =
        generate(
            parts = listOf(textPart(RecipeJsonContract.prompt), textPart(text)),
            lowResolutionMedia = false,
            sourceUrl = sourceUrl,
        )

    override suspend fun fromImages(images: List<ImageRef>, sourceUrl: String?): AiResult {
        val withBytes = images.mapNotNull { img -> img.bytes?.let { img.mimeType to it } }
        if (images.isEmpty() || withBytes.size != images.size) {
            return AiResult.Failure(AiFailureKind.UNSUPPORTED, "images without inline bytes cannot be sent")
        }
        val parts = listOf(textPart(RecipeJsonContract.prompt)) + withBytes.map { (mime, bytes) ->
            buildJsonObject {
                putJsonObject("inline_data") {
                    put("mime_type", mime)
                    put("data", Base64.encode(bytes))
                }
            }
        }
        return generate(parts, lowResolutionMedia = false, sourceUrl = sourceUrl)
    }

    override suspend fun fromVideoUrl(url: String): AiResult {
        val parts = listOf(
            buildJsonObject { putJsonObject("file_data") { put("file_uri", url) } },
            textPart(RecipeJsonContract.prompt),
        )
        return generate(parts, lowResolutionMedia = true, sourceUrl = url)
    }

    private fun textPart(text: String) = buildJsonObject { put("text", text) }

    private suspend fun generate(parts: List<JsonObject>, lowResolutionMedia: Boolean, sourceUrl: String?): AiResult {
        val body = buildJsonObject {
            putJsonArray("contents") {
                add(buildJsonObject { put("parts", JsonArray(parts)) })
            }
            putJsonObject("generationConfig") {
                put("responseMimeType", "application/json")
                put("responseSchema", RecipeJsonContract.responseSchema)
                if (lowResolutionMedia) put("mediaResolution", "MEDIA_RESOLUTION_LOW")
            }
        }
        var attempt = 0
        var status: Int
        var text: String
        while (true) {
            attempt++
            var retryAfter: Long? = null
            try {
                val response = http.post("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent") {
                    header("x-goog-api-key", apiKey)
                    contentType(ContentType.Application.Json)
                    setBody(body.toString())
                }
                status = response.status.value
                text = response.bodyAsText()
                retryAfter = response.headers["Retry-After"]?.trim()?.toLongOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e.isTimeout()) {
                    if (attempt > MAX_RETRIES) {
                        return AiResult.Failure(AiFailureKind.NETWORK, "timeout after $attempt attempts")
                    }
                    retryDelay(attempt, null)
                    continue
                }
                // Only the exception type is reported: messages can echo request details.
                return AiResult.Failure(AiFailureKind.NETWORK, "request failed: ${e::class.simpleName}")
            }
            if (status !in RETRYABLE_STATUSES || attempt > MAX_RETRIES) break
            retryDelay(attempt, retryAfter)
        }
        return when {
            status == 429 -> AiResult.Failure(AiFailureKind.QUOTA, "HTTP 429")
            status == 401 || status == 403 || (status == 400 && "API_KEY_INVALID" in text) ->
                AiResult.Failure(AiFailureKind.AUTH, "HTTP $status")
            status in RETRYABLE_STATUSES -> AiResult.Failure(AiFailureKind.NETWORK, "HTTP $status after $attempt attempts")
            status >= 500 -> AiResult.Failure(AiFailureKind.NETWORK, "HTTP $status")
            status !in 200..299 -> AiResult.Failure(AiFailureKind.BAD_RESPONSE, "HTTP $status")
            else -> parse(text, sourceUrl)
        }
    }

    private fun parse(responseBody: String, sourceUrl: String?): AiResult {
        val candidateText = runCatching {
            val root = Json.parseToJsonElement(responseBody) as JsonObject
            val candidate = (root["candidates"] as JsonArray)[0] as JsonObject
            val content = candidate["content"] as JsonObject
            val part = (content["parts"] as JsonArray)[0] as JsonObject
            (part["text"] as JsonPrimitive).contentOrNull
        }.getOrNull() ?: return AiResult.Failure(AiFailureKind.BAD_RESPONSE, "no candidate text in response")
        val draft = RecipeJsonContract.toDraft(candidateText, Provenance.CLOUD_AI, sourceUrl)
            ?: return AiResult.Failure(AiFailureKind.BAD_RESPONSE, "candidate text is not a recipe JSON object")
        return AiResult.Ok(draft)
    }
}

private const val MAX_RETRIES = 3

/**
 * Ktor timeouts are plain IOExceptions (not CancellationException), so a real coroutine cancellation never matches.
 * Connect/socket timeout classes are platform-specific in Ktor, hence the name check outside commonMain's reach.
 */
private fun Exception.isTimeout() =
    this is HttpRequestTimeoutException || this::class.simpleName?.endsWith("TimeoutException") == true

private const val MAX_RETRY_AFTER_SECONDS = 30L
private val RETRYABLE_STATUSES = setOf(429, 500, 502, 503, 504)

/** Backoff 2s, 4s, 8s for retries 1..3; a server `Retry-After` wins, capped at 30s. */
private suspend fun defaultRetryDelay(attempt: Int, retryAfterSeconds: Long?) {
    val seconds = retryAfterSeconds ?: (2L shl (attempt - 1))
    delay(minOf(seconds, MAX_RETRY_AFTER_SECONDS).coerceAtLeast(0) * 1000)
}
