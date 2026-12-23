package com.recipeapp.importer.extract

import com.recipeapp.importer.ai.AiFailureKind
import com.recipeapp.importer.ai.AiResult
import com.recipeapp.importer.ai.RecipeAiProvider
import com.recipeapp.importer.model.ConfidenceReport
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.ImportFailure
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.readingOrderText
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs rule extractors in order, then AI providers, stopping at the first draft that passes [Validator].
 * Provenance is recorded in `attempts` only for attempts that produced a draft or called an AI provider.
 * An extractor that throws counts as producing nothing. [cloudConsent] is asked at most once per run, and only
 * when a cloud provider that applies to the document is reached.
 */
class ExtractorChain(
    private val extractors: List<Extractor>,
    private val ai: List<RecipeAiProvider>,
    private val cloudConsent: suspend () -> Boolean,
) {
    private class Candidate(val draft: RecipeDraft, val report: ConfidenceReport)

    suspend fun run(doc: ImportDocument): ImportResult {
        if (doc.needsOcr) return ImportResult.Failure(ImportFailure.NeedsOcr, emptyList())

        val attempts = mutableListOf<Provenance>()
        val aiFailures = mutableListOf<AiFailureKind>()
        var fallback: Candidate? = null
        var cloudSkipped = false
        var aiTried = false

        fun consider(draft: RecipeDraft, leftovers: List<String>): ImportResult? {
            val report = Validator.check(draft, leftovers)
            if (report.passed) return ImportResult.Success(draft, report, attempts.toList(), aiFailures.toList())
            if (fallback == null) fallback = Candidate(draft, report)
            return null
        }

        for (extractor in extractors) {
            // Extractors parse untrusted input; one that throws is treated as producing nothing.
            val (draft, leftovers) = try {
                extractor.extractWithLeftovers(doc)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: continue
            attempts += draft.provenance
            consider(draft, leftovers)?.let { return it }
        }

        // Asked at most once, and only when a cloud provider that applies to this document is reached.
        var consent: Boolean? = null
        val text by lazy { (doc.plainText ?: doc.readingOrderText()).takeIf { it.isNotBlank() } }
        for (provider in ai) {
            val caps = provider.capabilities()
            val url = doc.sourceUrl
            val call: (suspend () -> AiResult)? = when {
                doc.kind == SourceKind.YOUTUBE && caps.video && url != null -> suspend { provider.fromVideoUrl(url) }
                doc.kind == SourceKind.IMAGE && caps.images && doc.images.isNotEmpty() ->
                    suspend { provider.fromImages(doc.images, url) }
                caps.text -> text?.let { t -> suspend { provider.fromText(t, url) } }
                else -> null
            }
            if (call == null) continue
            if (caps.isCloud && !(consent ?: cloudConsent().also { consent = it })) {
                cloudSkipped = true
                continue
            }
            val result = call()
            aiTried = true
            attempts += if (caps.isCloud) Provenance.CLOUD_AI else Provenance.ON_DEVICE_AI
            when (result) {
                is AiResult.Ok -> consider(result.draft, emptyList())?.let { return it }
                is AiResult.Failure -> aiFailures += result.kind
            }
        }

        fallback?.let { return ImportResult.Success(it.draft, it.report, attempts.toList(), aiFailures.toList()) }
        val reason = when {
            cloudSkipped -> ImportFailure.NeedsCloudConsent
            aiTried -> ImportFailure.NoExtractorPassed
            else -> ImportFailure.NotARecipe
        }
        return ImportResult.Failure(reason, attempts.toList(), aiFailures.toList())
    }
}
