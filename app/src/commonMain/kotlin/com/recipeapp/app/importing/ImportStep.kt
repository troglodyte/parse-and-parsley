package com.recipeapp.app.importing

import com.recipeapp.app.editor.RecipeForm
import com.recipeapp.core.importing.ImportOutcome
import com.recipeapp.core.markdown.RecipeDetails
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.importer.model.ImportFailure
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.Warning

/** What the review screen starts from. Built from an import outcome; nothing here is saved yet. */
class ReviewContent(
    val form: RecipeForm,
    val provenance: Provenance,
    /** True when no extractor produced anything and the form is empty. */
    val handEntered: Boolean = false,
    val warnings: List<Warning> = emptyList(),
    val unexplained: List<String> = emptyList(),
    val snapshot: ImportSnapshot? = null,
    /** Present when the source can be retried with an AI provider. */
    val extracted: ImportOutcome.Extracted? = null,
    /** One line shown above the editor (why it is empty, what to do). */
    val notice: String? = null,
    /** User data carried by a Markdown file; saved with the recipe. */
    val details: RecipeDetails? = null,
)

enum class NextAction { NONE, ALLOW_CLOUD, OPEN_SETTINGS }

/** The import ended without a draft to review. [retry] is set when [next] is [NextAction.ALLOW_CLOUD]. */
class ImportFailed(
    val message: String,
    val next: NextAction = NextAction.NONE,
    val retry: ImportOutcome.Extracted? = null,
)

/** Result of mapping an outcome: review something, or explain why not. */
sealed interface ImportStep {
    class Review(val content: ReviewContent) : ImportStep
    class Failed(val failure: ImportFailed) : ImportStep
}

/** Failure → plain message + next action (spec §6.3, plan P6 step 2). */
fun ImportOutcome.toStep(): ImportStep = when (this) {
    is ImportOutcome.Unreadable -> ImportStep.Failed(ImportFailed(message))
    ImportOutcome.NeedsCloudKey -> ImportStep.Failed(ImportFailed(
        "This needs cloud AI, and there is no Gemini key yet. Add one in Settings, then try again.", NextAction.OPEN_SETTINGS,
    ))
    ImportOutcome.NoOnDeviceAi -> ImportStep.Failed(ImportFailed("On-device AI is not available on this device."))
    is ImportOutcome.Markdown -> ImportStep.Review(ReviewContent(
        form = RecipeForm.fromDraft(imported.draft).copy(
            attribution = imported.details.attribution, prepTime = imported.details.prepTime.orEmpty(),
            cookTime = imported.details.cookTime.orEmpty(), tags = imported.details.tags, rating = imported.details.rating,
        ),
        provenance = imported.draft.provenance, snapshot = snapshot, details = imported.details,
    ))
    is ImportOutcome.Extracted -> when (val r = result) {
        is ImportResult.Success -> ImportStep.Review(ReviewContent(
            form = RecipeForm.fromDraft(r.draft), provenance = r.draft.provenance,
            warnings = r.report.warnings, unexplained = r.report.unexplained, snapshot = snapshot, extracted = this,
        ))
        is ImportResult.Failure -> when (r.reason) {
            ImportFailure.NeedsOcr -> ImportStep.Failed(ImportFailed(
                "This looks like a scan or photo with no readable text, and this device cannot read text from images.",
            ))
            ImportFailure.NeedsCloudConsent -> ImportStep.Failed(ImportFailed(
                "Cloud AI is needed to read this, and it was not allowed. Nothing was sent.", NextAction.ALLOW_CLOUD, this,
            ))
            ImportFailure.NotARecipe, ImportFailure.NoExtractorPassed -> ImportStep.Review(ReviewContent(
                form = RecipeForm(), provenance = Provenance.TEXT_RULES, handEntered = true, snapshot = snapshot, extracted = this,
                notice = if (r.reason == ImportFailure.NotARecipe) "This does not look like a recipe. You can fill one in by hand; the source is alongside."
                else "No extractor could read a recipe from this source. Fill it in by hand; the source is alongside.",
            ))
        }
    }
}
