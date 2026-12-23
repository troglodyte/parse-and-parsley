package com.recipeapp.app.drafts

import com.recipeapp.app.editor.RecipeForm
import com.recipeapp.app.importing.ReviewContent
import com.recipeapp.app.review.ReviewMemo
import com.recipeapp.core.data.UuidGenerator
import com.recipeapp.core.importing.ImportOutcome
import com.recipeapp.core.importing.MultiRecipe
import com.recipeapp.core.markdown.CookedEntry
import com.recipeapp.core.markdown.RecipeDetails
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.core.model.Ingredient
import com.recipeapp.core.model.IngredientGroup
import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.importer.model.ImportFailure
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Warning
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Raise it when a change makes older drafts unreadable; they are then removed. */
private const val VERSION = 1

private val json = Json { allowSpecialFloatingPointValues = true }

// Bytes never go into the JSON: every picture and PDF is a file, named here.

@Serializable
private class DraftDto(val version: Int, val edit: EditDto? = null, val review: ReviewDto? = null)

@Serializable
private class EditDto(val recipeId: String, val baseRating: Int, val form: FormDto)

@Serializable
private class ReviewDto(
    val original: FormDto,
    val form: FormDto,
    val oneRecipeConfirmed: Boolean,
    val provenance: Provenance,
    val handEntered: Boolean,
    val warnings: List<Warning>,
    val unexplained: List<String>,
    val notice: String?,
    val details: DetailsDto?,
    val snapshot: SnapshotDto?,
    val extracted: ExtractedDto?,
    /** Missing in drafts of version 0.1 of the app. */
    val recipeId: String? = null,
)

@Serializable
private class FormDto(
    val title: String, val sourceUrl: String?, val attribution: String?, val yield: String, val prepTime: String,
    val cookTime: String, val totalTime: String, val description: String, val groups: List<GroupDto>,
    val steps: List<String>, val notes: String, val tags: List<String>, val rating: Int, val heroImage: ImageDto?,
    val heroPath: String?,
)

@Serializable
private class GroupDto(val name: String?, val ingredients: List<IngredientDto>)

@Serializable
private class IngredientDto(
    val raw: String, val quantityMin: Double?, val quantityMax: Double?, val unit: String?, val name: String?,
    val preparation: String?, val category: String?,
)

@Serializable
private class ImageDto(val id: String, val mimeType: String, val url: String?, val file: String?)

@Serializable
private class DetailsDto(
    val attribution: String?, val prepTime: String?, val cookTime: String?, val tags: List<String>, val rating: Int,
    val archived: Boolean, val cooked: List<CookedDto>,
)

@Serializable
private class CookedDto(val cookedAt: Long, val note: String?)

@Serializable
private class SnapshotDto(val kind: SourceKind, val sourceUrl: String?, val text: String?, val files: List<SnapshotFileDto>)

@Serializable
private class SnapshotFileDto(val name: String, val file: String)

/** [document] without its images, which are [images]. */
@Serializable
private class ExtractedDto(
    val document: ImportDocument, val images: List<ImageDto>, val multiRecipe: List<SectionDto>?, val lowConfidence: List<String>,
)

@Serializable
private class SectionDto(val name: String, val ingredientText: String)

/** [put] stores one file and returns its name. */
internal fun encodeDraft(draft: Draft, put: (ByteArray) -> String): String = json.encodeToString(
    when (draft) {
        is Draft.Edit -> DraftDto(VERSION, edit = EditDto(draft.recipeId, draft.baseRating, draft.form.toDto(put)))
        is Draft.Review -> DraftDto(VERSION, review = draft.memo.toDto(put))
    },
)

/** Throws on anything it can't read whole. [get] returns the file of a name. */
internal fun decodeDraft(text: String, get: (String) -> ByteArray): Draft {
    val dto = json.decodeFromString<DraftDto>(text)
    require(dto.version == VERSION) { "unknown draft version ${dto.version}" }
    dto.edit?.let { return Draft.Edit(it.recipeId, it.form.toForm(get), it.baseRating) }
    return Draft.Review(requireNotNull(dto.review) { "empty draft" }.toMemo(get))
}

private fun ReviewMemo.toDto(put: (ByteArray) -> String) = ReviewDto(
    original.toDto(put), form.toDto(put), oneRecipeConfirmed, content.provenance, content.handEntered, content.warnings,
    content.unexplained, content.notice,
    content.details?.let { d ->
        DetailsDto(d.attribution, d.prepTime, d.cookTime, d.tags, d.rating, d.archived, d.cooked.map { CookedDto(it.cookedAt, it.note) })
    },
    content.snapshot?.let { s -> SnapshotDto(s.kind, s.sourceUrl, s.text, s.files.map { SnapshotFileDto(it.key, put(it.value)) }) },
    content.extracted?.let { e ->
        ExtractedDto(
            e.document.copy(images = emptyList()), e.document.images.map { it.toDto(put) },
            e.multiRecipe?.sections?.map { SectionDto(it.name, it.ingredientText) }, e.lowConfidenceLines,
        )
    },
    recipeId,
)

private fun ReviewDto.toMemo(get: (String) -> ByteArray): ReviewMemo {
    val snapshot = snapshot?.let { s ->
        // The names become paths when the recipe is saved.
        require(s.files.none { it.name.startsWith("/") || ".." in it.name.split('/') }) { "bad snapshot file name" }
        ImportSnapshot(s.kind, s.sourceUrl, s.text, s.files.associate { it.name to get(it.file) })
    }
    val extracted = extracted?.let { e ->
        ImportOutcome.Extracted(
            // What the extractor returned is already in the forms; a retry only needs the document.
            ImportResult.Failure(ImportFailure.NoExtractorPassed, emptyList()),
            requireNotNull(snapshot) { "a retry needs the source" },
            e.document.copy(images = e.images.map { it.toRef(get) }),
            e.multiRecipe?.let { sections -> MultiRecipe(sections.map { MultiRecipe.Section(it.name, it.ingredientText) }) },
            e.lowConfidence,
        )
    }
    val original = original.toForm(get)
    val details = details?.let { d ->
        RecipeDetails(d.attribution, d.prepTime, d.cookTime, d.tags, d.rating, d.archived, d.cooked.map { CookedEntry(it.cookedAt, it.note) })
    }
    val content = ReviewContent(original, provenance, handEntered, warnings, unexplained, snapshot, extracted, notice, details)
    return ReviewMemo(content, original, form.toForm(get), oneRecipeConfirmed, recipeId ?: UuidGenerator.newId())
}

private fun RecipeForm.toDto(put: (ByteArray) -> String) = FormDto(
    title, sourceUrl, attribution, yield, prepTime, cookTime, totalTime, description,
    groups.map { g ->
        GroupDto(g.name, g.ingredients.map { IngredientDto(it.raw, it.quantityMin, it.quantityMax, it.unit, it.name, it.preparation, it.category) })
    },
    steps, notes, tags, rating, heroImage?.toDto(put), heroPath,
)

private fun FormDto.toForm(get: (String) -> ByteArray) = RecipeForm(
    title, sourceUrl, attribution, yield, prepTime, cookTime, totalTime, description,
    groups.map { g ->
        IngredientGroup(g.name, g.ingredients.map { Ingredient(it.raw, it.quantityMin, it.quantityMax, it.unit, it.name, it.preparation, it.category) })
    },
    steps, notes, tags, rating, heroImage?.toRef(get), heroPath,
)

private fun ImageRef.toDto(put: (ByteArray) -> String) = ImageDto(id, mimeType, url, bytes?.let(put))

private fun ImageDto.toRef(get: (String) -> ByteArray) = ImageRef(id, mimeType, file?.let(get), url)
