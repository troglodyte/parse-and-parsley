package com.recipeapp.eval

import com.recipeapp.importer.ai.AiFailureKind
import com.recipeapp.importer.ai.LocalModelException
import com.recipeapp.importer.ai.LocalTextModel
import io.ktor.client.HttpClient
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * A desktop stand-in for Gemini Nano: a local Ollama model held to Nano's token budget, so the on-device path
 * (prompt, chunking, merging) can be exercised without the phone. Its accuracy says nothing about Nano's.
 */
class OllamaTextModel(
    private val http: HttpClient,
    private val model: String,
    private val limit: Int = NANO_TOKEN_LIMIT,
    private val baseUrl: String = "http://localhost:11434",
) : LocalTextModel {
    override suspend fun tokenLimit() = limit

    /** No tokenizer here; 3 characters per token over-counts English, keeping chunks within a real 4k window. */
    override suspend fun countTokens(prompt: String) = (prompt.length + 2) / 3

    override suspend fun generate(prompt: String, maxOutputTokens: Int): String {
        val body = buildJsonObject {
            put("model", model)
            put("prompt", prompt)
            put("stream", false)
            put("think", false)
            put("format", "json")
            putJsonObject("options") {
                put("temperature", 0)
                put("num_predict", maxOutputTokens)
                put("num_ctx", limit * 2)
            }
        }
        val response = try {
            http.post("$baseUrl/api/generate") { contentType(ContentType.Application.Json); setBody(body.toString()) }
        } catch (e: Exception) {
            throw LocalModelException(AiFailureKind.NETWORK, "ollama: ${e::class.simpleName}: ${e.message}")
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw LocalModelException(AiFailureKind.UNSUPPORTED, "ollama HTTP ${response.status.value}: ${text.take(200)}")
        return runCatching { Json.parseToJsonElement(text).jsonObject["response"]!!.jsonPrimitive.content }
            .getOrElse { throw LocalModelException(AiFailureKind.BAD_RESPONSE, "ollama: unexpected body") }
    }

    companion object {
        /** Gemini Nano's typical context window per the ML Kit docs (input + output). */
        const val NANO_TOKEN_LIMIT = 4000
    }
}
