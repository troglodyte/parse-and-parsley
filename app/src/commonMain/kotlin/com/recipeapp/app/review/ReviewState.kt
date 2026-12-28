package com.recipeapp.app.review

import com.recipeapp.app.editor.RecipeEditor
import com.recipeapp.app.editor.RecipeForm
import com.recipeapp.core.importing.ImageCropper
import com.recipeapp.core.importing.ImportSource
import com.recipeapp.core.importing.MultiRecipeDetector
import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.ImportResult
import com.recipeapp.app.importing.ImportStep
import com.recipeapp.app.importing.ReviewContent
import com.recipeapp.app.importing.toStep
import com.recipeapp.core.data.NewRecipeExtras
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.data.UuidGenerator
import com.recipeapp.core.importing.AiChoice
import com.recipeapp.core.importing.PdfPageRenderer
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.Warning
import com.recipeapp.core.importing.ImportOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/** What the header of the review screen shows; replaced as a whole when an AI retry succeeds. */
data class ReviewInfo(
    val provenance: Provenance,
    val handEntered: Boolean,
    val warnings: List<Warning>,
    val unexplained: List<String>,
    val notice: String?,
    /** Lines of the OCR text that were hard to read; highlighted in the source like [unexplained]. */
    val lowConfidence: List<String> = emptyList(),
    /** Number of recipes the source seems to hold while the user has not yet chosen; 0 = no question open. Save is blocked while > 0. */
    val multiRecipeCount: Int = 0,
    /** True when "Crop to one recipe" can be offered (an image source, with a cropper and a way to re-import). */
    val canCrop: Boolean = false,
)

/** Everything needed to put a review back after the app was killed: see [ReviewState.memo]. */
class ReviewMemo(
    val content: ReviewContent,
    /** What the editor compares [form] with. */
    val original: RecipeForm,
    val form: RecipeForm,
    val oneRecipeConfirmed: Boolean,
    /** The id the recipe will be saved under, by which a draft left behind after the save is recognised. */
    val recipeId: String = UuidGenerator.newId(),
)

/**
 * One draft under review. Edits go to [editor] only; **nothing reaches the repository until [save]**, and leaving
 * without saving writes nothing. [retry] reruns one AI provider on the same source and replaces the form.
 * The AI buttons show when [onDeviceAvailable] / [cloudAvailable] say so (cloud still asks consent per the user's setting).
 */
class ReviewState(
    initial: ReviewContent,
    private val repo: RecipeRepository,
    private val scope: CoroutineScope,
    private val retryFn: suspend (ImportOutcome.Extracted, AiChoice) -> ImportOutcome,
    private val pageRenderer: PdfPageRenderer? = null,
    val onDeviceAvailable: Boolean = false,
    private val cloudKeyPresent: () -> Boolean = { false },
    /** Re-runs an import (for "Crop to one recipe"); null = cropping is not offered. */
    private val reimport: (suspend (ImportSource) -> ImportOutcome)? = null,
    private val cropper: ImageCropper? = null,
) {
    private var content = initial
    val editor = RecipeEditor(initial.form)
    /** The tags to suggest while one is typed. */
    val knownTags: List<String> = repo.tagsInUse()
    val snapshot: ImportSnapshot? get() = content.snapshot
    val sourceKind: SourceKind? get() = content.snapshot?.kind

    private var recipeId = UuidGenerator.newId()
    private var oneRecipeConfirmed = false
    private val _info = MutableStateFlow(infoOf(initial))
    val info: StateFlow<ReviewInfo> = _info

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _message = MutableStateFlow<String?>(null)
    /** Last retry problem, shown under the buttons. */
    val message: StateFlow<String?> = _message

    private val _revision = MutableStateFlow(0)
    /** Counts the replacements of the source and the extraction, which [info] and the form need not show. */
    val revision: StateFlow<Int> = _revision

    /** Set once this review was saved or given up, so that a late autosave can't store it again. */
    internal var draftEnded = false

    private val _savedId = MutableStateFlow<String?>(null)
    /** Set once [save] has written the recipe. */
    val savedId: StateFlow<String?> = _savedId

    val cloudAvailable: Boolean get() = content.extracted != null && cloudKeyPresent()
    val canRetry: Boolean get() = content.extracted != null

    fun memo() = ReviewMemo(content, editor.baseline, editor.form.value, oneRecipeConfirmed, recipeId)

    /** Takes up a review where [memo] left it; this state was built from `memo.content`. */
    fun restore(memo: ReviewMemo) {
        recipeId = memo.recipeId
        oneRecipeConfirmed = memo.oneRecipeConfirmed
        editor.restore(memo.original, memo.form)
        _info.value = infoOf(content)
    }

    /** Rerun [with] on the same document. Failure leaves the current edits alone and sets [message]. */
    fun retry(with: AiChoice) {
        val prev = content.extracted ?: return
        if (_busy.value) return
        _busy.value = true
        _message.value = null
        scope.launch {
            try {
                when (val step = retryFn(prev, with).toStep()) {
                    is ImportStep.Review -> if (step.content.handEntered) {
                        _message.value = "That AI could not read a recipe from this source either. Your edits are unchanged."
                    } else {
                        content = step.content.let { new ->
                            // A retry keeps the snapshot and the source's own details.
                            ReviewContent(new.form, new.provenance, new.handEntered, new.warnings, new.unexplained,
                                content.snapshot, new.extracted ?: prev, new.notice, content.details)
                        }
                        oneRecipeConfirmed = false // a new result is a new question
                        editor.replace(content.form)
                        _info.value = infoOf(content)
                        _revision.value++
                    }
                    is ImportStep.Failed -> _message.value = step.failure.message
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _message.value = "Something went wrong: ${e.message}"
            } finally { _busy.value = false }
        }
    }

    /** "It's one recipe": each detected section becomes a named ingredient group, and Save is allowed. */
    fun acceptAsOneRecipe() {
        val hit = content.extracted?.multiRecipe
        if (hit != null) {
            // From the current form, not the original draft, so ingredient edits made so far survive.
            val form = editor.form.value
            val combined = RecipeForm.fromDraft(MultiRecipeDetector.combine(form.toDraft(content.provenance), hit))
            editor.replace(form.copy(groups = combined.groups))
        }
        oneRecipeConfirmed = true
        _info.value = infoOf(content)
    }

    /** The snapshot text split into lines, with the unexplained and hard-to-read ones flagged. What the source panel shows. */
    fun sourceLines(): List<SourceLine> {
        val text = snapshot?.text ?: return emptyList()
        val i = _info.value
        return highlightLines(text, i.unexplained + i.lowConfidence)
    }

    /** The stored image pages of an image import (`page-N.jpg`, in page order); empty for other sources. */
    fun imagePages(): List<ByteArray> {
        val files = content.snapshot?.takeIf { it.kind == SourceKind.IMAGE }?.files ?: return emptyList()
        return files.entries.mapNotNull { (name, bytes) -> PAGE_NAME.matchEntire(name)?.let { it.groupValues[1].toInt() to bytes } }
            .sortedBy { it.first }.map { it.second }
    }

    /**
     * Replaces page [index] with [cropped] and imports the pages again. The review is replaced when something readable
     * comes out; otherwise it stays as it was and [message] says so.
     */
    fun cropPage(index: Int, cropped: ByteArray) {
        val again = reimport ?: return
        val pages = imagePages().toMutableList()
        if (index !in pages.indices || _busy.value) return
        pages[index] = cropped
        _busy.value = true
        _message.value = null
        scope.launch {
            try {
                when (val step = again(ImportSource.Images(pages)).toStep()) {
                    is ImportStep.Review -> if (step.content.handEntered) {
                        _message.value = "Nothing readable was found in that crop. The recipe is unchanged."
                    } else {
                        val keepHero = editor.form.value.heroImage
                        content = step.content
                        this@ReviewState.pages = null
                        oneRecipeConfirmed = false
                        editor.replace(content.form.let { if (it.heroImage == null && keepHero != null) it.copy(heroImage = keepHero) else it })
                        _info.value = infoOf(content)
                        _revision.value++
                    }
                    is ImportStep.Failed -> _message.value = step.failure.message
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _message.value = "Something went wrong: ${e.message}"
            } finally { _busy.value = false }
        }
    }

    /** "Set as recipe main image": the review's recipe will be saved with [bytes] (a JPEG) as its picture. */
    fun setHeroImage(bytes: ByteArray) {
        editor.setHeroImage(ImageRef("hero", "image/jpeg", bytes, null))
    }

    private var pages: List<ByteArray>? = null

    /** Pages to show beside the draft: stored image pages, or the rendered pages of a PDF. */
    suspend fun sourcePages(): List<ByteArray> = imagePages().ifEmpty { pdfPages() }

    /** Page images of a PDF source (empty for other sources). Rendered once, off the main thread. */
    suspend fun pdfPages(): List<ByteArray> {
        pages?.let { return it }
        val bytes = content.snapshot?.files?.get(PDF_NAME) ?: return emptyList()
        val renderer = pageRenderer ?: return emptyList()
        return withContext(Dispatchers.Default) {
            try { renderer.render(bytes) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
        }.also { pages = it }
    }

    /** Writes the recipe once and returns its id; a second call returns the same id without writing again. */
    fun save(): String {
        _savedId.value?.let { return it }
        check(_info.value.multiRecipeCount == 0) { "Choose what to do about the extra recipes first" }
        val form = editor.form.value
        val extras = content.details
        val rendered = pages.orEmpty()
        val snapshot = content.snapshot?.let { s ->
            if (rendered.isEmpty()) s else s.copy(files = s.files + rendered.mapIndexed { i, b -> "page-${i + 1}.png" to b })
        }
        // One transaction: the draft plus everything it cannot carry (tags, rating, times, attribution, cooked dates).
        val extrasToSave = NewRecipeExtras(
            attribution = form.attribution, prepTime = form.prepTime.trim().ifEmpty { null },
            cookTime = form.cookTime.trim().ifEmpty { null }, rating = form.rating, tags = form.tags,
            archived = extras?.archived ?: false, cooked = extras?.cooked.orEmpty(),
        )
        val saved = repo.saveNew(form.toDraft(content.provenance), snapshot?.kind ?: SourceKind.TEXT, snapshot, extrasToSave, recipeId)
        _savedId.value = saved.id
        return saved.id
    }

    private fun infoOf(c: ReviewContent) = ReviewInfo(
        c.provenance, c.handEntered, c.warnings, c.unexplained, c.notice,
        lowConfidence = c.extracted?.lowConfidenceLines.orEmpty(),
        multiRecipeCount = if (oneRecipeConfirmed) 0 else c.extracted?.multiRecipe?.sections?.size ?: 0,
        canCrop = c.snapshot?.kind == SourceKind.IMAGE && reimport != null && cropper != null,
    )

    companion object {
        const val PDF_NAME = "original.pdf"

        private val PAGE_NAME = Regex("page-(\\d+)\\.jpg")
    }
}

/** A line of the snapshot text, and whether the extractor could not explain it. */
data class SourceLine(val text: String, val unexplained: Boolean)

/**
 * Splits [text] into lines and marks those that match an entry of [unexplained] (ignoring case and surrounding
 * spaces; an entry may be a part of the line).
 */
fun highlightLines(text: String, unexplained: List<String>): List<SourceLine> {
    val needles = unexplained.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    return text.lines().map { line ->
        val l = line.trim().lowercase()
        SourceLine(line, l.isNotEmpty() && needles.any { it == l || l.contains(it) || (l.length > 3 && it.contains(l)) })
    }
}

/** Plain-words sentence for each [Warning]. */
fun Warning.plain(): String = when (this) {
    Warning.NO_STEPS -> "No method steps were found. Add them in the Steps section."
    Warning.LOW_PARSE_RATIO -> "Some ingredient lines could not be understood. Check the amounts and names."
    Warning.UNEXPLAINED_TEXT -> "Some lines of the source were not used anywhere in the recipe. They are highlighted in the source."
    Warning.STEP_NUMBER_GAP -> "The steps are numbered with a gap, so a step may be missing."
    Warning.NO_TITLE -> "No title was found. Type one before saving."
    Warning.LOW_OCR_CONFIDENCE -> "Some text in the photo was hard to read. Check those lines against the original."
}

/** "Read from structured data on the page", etc. */
fun Provenance.plain(): String = when (this) {
    Provenance.STRUCTURED_DATA -> "structured recipe data on the page"
    Provenance.LAYOUT_RULES -> "PDF layout rules"
    Provenance.TEXT_RULES -> "text rules"
    Provenance.ON_DEVICE_AI -> "on-device AI"
    Provenance.CLOUD_AI -> "cloud AI"
    Provenance.MARKDOWN -> "a Markdown file"
}
