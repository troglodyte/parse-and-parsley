package com.recipeapp.eval

import com.recipeapp.importer.ai.AiFailureKind
import com.recipeapp.importer.ai.LocalModelException
import com.recipeapp.importer.ai.LocalTextModel
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.addJsonObject

/**
 * A desktop stand-in for Gemini Nano: an open Gemma model on the Gemini API (free tier), held to Nano's token budget.
 * Plain generateContent with the JSON shape in the prompt, as on the phone. Bigger than Nano, so an upper bound.
 */
class GemmaTextModel(
    private val http: HttpClient,
    private val apiKey: String,
    private val model: String,
    private val limit: Int = OllamaTextModel.NANO_TOKEN_LIMIT,
) : LocalTextModel {
    override suspend fun tokenLimit() = limit

    /** Estimated like [OllamaTextModel], to spare the free-tier quota the chunker's many count calls. */
    override suspend fun countTokens(prompt: String) = (prompt.length + 2) / 3

    override suspend fun generate(prompt: String, maxOutputTokens: Int): String {
        val body = buildJsonObject {
            putJsonArray("contents") { addJsonObject { putJsonArray("parts") { addJsonObject { put("text", prompt) } } } }
            putJsonObject("generationConfig") {
                put("temperature", 0)
                // Gemma 4 thinks before answering and thoughts count as output; Nano does not think. Keep thinking
                // minimal and give it headroom so the answer itself gets the same budget Nano would.
                put("maxOutputTokens", maxOutputTokens + THOUGHT_HEADROOM)
                putJsonObject("thinkingConfig") { put("thinkingLevel", "MINIMAL") }
            }
        }.toString()
        var wait = 5_000L
        repeat(ATTEMPTS) { attempt ->
            val response = try {
                http.post("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent") {
                    header("x-goog-api-key", apiKey)
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            } catch (e: Exception) {
                throw LocalModelException(AiFailureKind.NETWORK, "gemma: ${e::class.simpleName}")
            }
            val text = response.bodyAsText()
            when {
                response.status.isSuccess() -> return answerText(text)
                response.status.value in RETRYABLE && attempt < ATTEMPTS - 1 -> { delay(wait); wait = (wait * 2).coerceAtMost(60_000L) }
                response.status.value == 429 -> throw LocalModelException(AiFailureKind.QUOTA, "gemma HTTP 429")
                response.status.value in listOf(400, 401, 403) -> throw LocalModelException(AiFailureKind.AUTH, "gemma HTTP ${response.status.value}: ${text.take(200)}")
                else -> throw LocalModelException(AiFailureKind.NETWORK, "gemma HTTP ${response.status.value}")
            }
        }
        throw LocalModelException(AiFailureKind.NETWORK, "gemma: retries exhausted")
    }

    /** Concatenated non-thought text parts of the first candidate. */
    private fun answerText(body: String): String {
        val root = runCatching { Json.parseToJsonElement(body) as JsonObject }.getOrNull()
        val parts = ((root?.get("candidates") as? JsonArray)?.firstOrNull() as? JsonObject)
            ?.let { (it["content"] as? JsonObject)?.get("parts") as? JsonArray }
            ?: throw LocalModelException(AiFailureKind.BAD_RESPONSE, "gemma: no candidate parts")
        return parts.mapNotNull { p ->
            (p as? JsonObject)?.takeIf { it["thought"]?.jsonPrimitive?.booleanOrNull != true }?.get("text")?.jsonPrimitive?.contentOrNull
        }.joinToString("")
    }

    private companion object {
        val RETRYABLE = setOf(429, 500, 502, 503, 504)
        const val ATTEMPTS = 8
        const val THOUGHT_HEADROOM = 2048
    }
}
