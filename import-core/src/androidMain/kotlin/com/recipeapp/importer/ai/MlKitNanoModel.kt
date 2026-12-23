package com.recipeapp.importer.ai

import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.common.GenAiException.ErrorCode
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toKotlinDuration

/** On-device extraction with Gemini Nano through the ML Kit GenAI Prompt API (spec §6.3). Must run in the foreground. */
fun GeminiNanoProvider(model: GenerativeModel = Generation.getClient()): RecipeAiProvider =
    OnDeviceAiProvider(MlKitNanoModel(model))

/** Model readiness, for a status screen. */
enum class NanoStatus { AVAILABLE, DOWNLOADABLE, DOWNLOADING, UNAVAILABLE }

suspend fun GenerativeModel.nanoStatus(): NanoStatus = when (checkStatus()) {
    FeatureStatus.AVAILABLE -> NanoStatus.AVAILABLE
    FeatureStatus.DOWNLOADABLE -> NanoStatus.DOWNLOADABLE
    FeatureStatus.DOWNLOADING -> NanoStatus.DOWNLOADING
    else -> NanoStatus.UNAVAILABLE
}

class MlKitNanoModel(private val model: GenerativeModel) : LocalTextModel {

    override suspend fun tokenLimit(): Int = call { model.getTokenLimit() }

    override suspend fun countTokens(prompt: String): Int =
        call { model.countTokens(generateContentRequest(TextPart(prompt)) {}).totalTokens }

    override suspend fun generate(prompt: String, maxOutputTokens: Int): String {
        val request = generateContentRequest(TextPart(prompt)) {
            temperature = 0f // extraction, not creativity
            topK = 1
            candidateCount = 1
            this.maxOutputTokens = maxOutputTokens
        }
        // BUSY is contention: retry with the delay the API suggests, else exponential backoff.
        var backoff = 500.milliseconds
        repeat(MAX_BUSY_RETRIES) {
            try {
                return call { model.generateContent(request) }.candidates.firstOrNull()?.text.orEmpty()
            } catch (e: LocalModelException) {
                val busy = e.cause as? GenAiException
                if (busy?.errorCode != ErrorCode.BUSY) throw e
                val suggested = busy.retryDelay?.toKotlinDuration()
                delay(suggested?.takeIf { it.isPositive() } ?: backoff)
                backoff = (backoff * 2).coerceAtMost(8.seconds)
            }
        }
        return call { model.generateContent(request) }.candidates.firstOrNull()?.text.orEmpty()
    }

    private inline fun <T> call(block: () -> T): T = try {
        block()
    } catch (e: GenAiException) {
        throw LocalModelException(kindOf(e.errorCode), "GenAiException ${e.errorCode}: ${e.message}").also { it.initCause(e) }
    }

    private companion object {
        const val MAX_BUSY_RETRIES = 6

        fun kindOf(code: Int): AiFailureKind = when (code) {
            ErrorCode.BUSY, ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> AiFailureKind.QUOTA
            ErrorCode.REQUEST_TOO_LARGE, ErrorCode.RESPONSE_PROCESSING_ERROR, ErrorCode.RESPONSE_GENERATION_ERROR -> AiFailureKind.BAD_RESPONSE
            else -> AiFailureKind.UNSUPPORTED // not available, background use blocked, needs update, etc.
        }
    }
}
