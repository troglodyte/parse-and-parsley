package com.recipeapp.importer.model

import com.recipeapp.importer.ai.AiFailureKind
import kotlinx.serialization.Serializable

@Serializable
enum class Warning { NO_STEPS, LOW_PARSE_RATIO, UNEXPLAINED_TEXT, STEP_NUMBER_GAP, NO_TITLE, LOW_OCR_CONFIDENCE }

@Serializable
data class ConfidenceReport(
    val passed: Boolean,
    val warnings: List<Warning>,
    val unexplained: List<String>,
    val parsedIngredientRatio: Double,
)

enum class ImportFailure { NeedsOcr, NotARecipe, NeedsCloudConsent, NoExtractorPassed }

/** [aiFailures]: why each AI provider that was called failed, in call order (e.g. a revoked key or exhausted quota). */
sealed interface ImportResult {
    data class Success(
        val draft: RecipeDraft,
        val report: ConfidenceReport,
        val attempts: List<Provenance>,
        val aiFailures: List<AiFailureKind> = emptyList(),
    ) : ImportResult

    data class Failure(
        val reason: ImportFailure,
        val attempts: List<Provenance>,
        val aiFailures: List<AiFailureKind> = emptyList(),
    ) : ImportResult
}
