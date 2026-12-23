package com.recipeapp.importer.ai

import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import kotlin.coroutines.cancellation.CancellationException

/**
 * Recipe extraction with a small on-device model (spec §6.2 step 3). The model has no response schema, so the JSON
 * shape is described in the prompt. Sources too long for one request are split by [TextChunker] and the per-chunk
 * drafts combined by [DraftMerger].
 */
class OnDeviceAiProvider(private val model: LocalTextModel) : RecipeAiProvider {

    override fun capabilities() = AiCapabilities(isCloud = false, text = true, images = false, video = false)

    override suspend fun fromImages(images: List<ImageRef>, sourceUrl: String?): AiResult =
        AiResult.Failure(AiFailureKind.UNSUPPORTED, "on-device model takes text only")

    override suspend fun fromVideoUrl(url: String): AiResult =
        AiResult.Failure(AiFailureKind.UNSUPPORTED, "on-device model takes text only")

    override suspend fun fromText(text: String, sourceUrl: String?): AiResult = try {
        extract(text, sourceUrl)
    } catch (e: CancellationException) {
        throw e
    } catch (e: LocalModelException) {
        AiResult.Failure(e.kind, e.message.orEmpty())
    }

    private suspend fun extract(text: String, sourceUrl: String?): AiResult {
        val limit = model.tokenLimit()
        // Output copies source text verbatim, so it needs about as many tokens as the chunk: split the rest evenly.
        val overhead = model.countTokens(prompt("", 1, 1))
        val maxOutput = (limit - overhead) / 2
        if (maxOutput < MIN_OUTPUT_TOKENS) {
            return AiResult.Failure(AiFailureKind.UNSUPPORTED, "token limit $limit leaves no room for output")
        }
        // Budget against the longest header (part n of n) the real prompts will carry.
        val chunks = TextChunker.chunk(text) { model.countTokens(prompt(it, 99, 99)) + maxOutput <= limit }
        if (chunks.isEmpty()) return AiResult.Failure(AiFailureKind.BAD_RESPONSE, "empty input")

        val parts = mutableListOf<RecipeDraft>()
        for ((i, chunk) in chunks.withIndex()) {
            val raw = model.generate(prompt(chunk, i + 1, chunks.size), maxOutput)
            val json = RecipeJsonContract.jsonObjectIn(raw)
                ?: return AiResult.Failure(AiFailureKind.BAD_RESPONSE, "part ${i + 1}/${chunks.size}: no JSON object in output")
            parts += RecipeJsonContract.toDraft(json, Provenance.ON_DEVICE_AI, sourceUrl, requireTitle = chunks.size == 1)
                ?: return AiResult.Failure(AiFailureKind.BAD_RESPONSE, "part ${i + 1}/${chunks.size}: JSON does not match the recipe shape")
        }
        val draft = DraftMerger.merge(parts)
            ?: return AiResult.Failure(AiFailureKind.BAD_RESPONSE, "no part of ${chunks.size} named the recipe")
        return AiResult.Ok(draft)
    }

    internal fun prompt(source: String, part: Int, parts: Int): String = buildString {
        appendLine(RecipeJsonContract.prompt)
        appendLine("Reply with only one JSON object of this shape, nothing else:")
        appendLine(JSON_SHAPE)
        if (parts > 1) {
            appendLine("The source is split into $parts parts; this is part $part. Extract only what is in this part.")
            appendLine("Use \"\" for title if this part does not name the recipe, and empty arrays for what it lacks.")
        }
        appendLine()
        appendLine("Source:")
        append(source)
    }

    internal companion object {
        const val MIN_OUTPUT_TOKENS = 256
        val JSON_SHAPE = """{"title": string, "yield": string or null, "totalTime": string or null, """ +
            """"ingredientGroups": [{"name": string or null, "items": [string]}], "steps": [string], "notes": [string]}"""
    }
}
