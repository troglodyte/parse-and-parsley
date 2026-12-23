package com.recipeapp.app.importing

import com.recipeapp.app.review.ReviewMemo
import com.recipeapp.app.review.ReviewState
import com.recipeapp.core.importing.AiChoice
import com.recipeapp.core.importing.ImportOutcome
import com.recipeapp.core.importing.ImportSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

sealed interface ImportPhase {
    /** The entry screen: paste or pick. */
    data object Idle : ImportPhase
    data class Working(val label: String) : ImportPhase
    data class Failed(val failure: ImportFailed) : ImportPhase
    /** A draft is ready; [review] holds it until the user saves or leaves. */
    data class Reviewing(val review: ReviewState) : ImportPhase
}

/**
 * Entry → progress → review for one import at a time. Lives for the whole app session (see `App`) so that the
 * Import and Review screens share it. [import] and [retry] are the [com.recipeapp.core.importing.ImportService]
 * calls; [reviewOf] builds the review state for a draft.
 */
class ImportState(
    private val scope: CoroutineScope,
    private val import: suspend (ImportSource) -> ImportOutcome,
    private val retry: suspend (ImportOutcome.Extracted, AiChoice) -> ImportOutcome,
    /** Called when an import ends in a review, also while the app is in the background and draws nothing. */
    private val onReviewReady: (ReviewState) -> Unit = {},
    /** Called when a review is replaced or dropped, whatever does it. */
    private val onReviewGone: (ReviewState) -> Unit = {},
    private val reviewOf: (ReviewContent) -> ReviewState,
) {
    private val _phase = MutableStateFlow<ImportPhase>(ImportPhase.Idle)
    val phase: StateFlow<ImportPhase> = _phase
    private var job: Job? = null

    private val _prefill = MutableStateFlow<ImportSource?>(null)
    /** A shared link, text or file waiting on the entry screen for the user to press Import. Nothing runs for it yet. */
    val prefill: StateFlow<ImportSource?> = _prefill

    /** Counts the shares, so that the screen can tell a new one from one it has already shown. */
    var shareCount = 0
        private set

    /** Puts a stored review back on the Review screen. */
    fun resume(memo: ReviewMemo): ReviewState {
        job?.cancel()
        _prefill.value = null
        val review = reviewOf(memo.content).also { it.restore(memo) }
        move(ImportPhase.Reviewing(review))
        return review
    }

    /** Shows [source] on the entry screen without reading it. Cancels whatever was running. */
    fun prefill(source: ImportSource) { job?.cancel(); shareCount++; _prefill.value = source; move(ImportPhase.Idle) }

    /** Starts an import; shows [ImportPhase.Working] straight away. */
    fun start(source: ImportSource) { _prefill.value = null; run(source) }

    private fun run(source: ImportSource) = launch("Reading the recipe…") { import(source) }

    /** [file] is read as a PDF, Markdown or zip by its name. */
    fun startFile(file: PickedFile) {
        val source = try { file.toImportSource() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            return fail("Could not open ${file.name}: ${e.message}")
        } ?: return fail("Choose a PDF, a Markdown file or a zip from this app.")
        _prefill.value = null
        run(source)
    }

    /** Photos, screenshots or scanner pages, in reading order. */
    fun startImages(pages: List<ByteArray>) { _prefill.value = null; run(ImportSource.Images(pages)) }

    /** A scanner or picker result: the pages are imported, a refusal is shown as the failure. */
    fun startPages(result: PickResult) = when (result) {
        is PickResult.Pages -> startImages(result.pages)
        is PickResult.Refused -> fail(result.message)
    }

    /** After "cloud not allowed": ask again and, if allowed, run the cloud provider on the same document. */
    fun retryWithCloud() {
        val failed = (_phase.value as? ImportPhase.Failed)?.failure?.retry ?: return
        launch("Asking cloud AI…") { retry(failed, AiChoice.CLOUD) }
    }

    fun fail(message: String) { job?.cancel(); move(ImportPhase.Failed(ImportFailed(message))) }

    /** Back to the entry screen; cancels a running import. Unsaved review state is dropped. */
    fun reset() { job?.cancel(); _prefill.value = null; move(ImportPhase.Idle) }

    private fun move(to: ImportPhase) {
        val old = (_phase.value as? ImportPhase.Reviewing)?.review
        _phase.value = to
        if (old != null && (to as? ImportPhase.Reviewing)?.review !== old) onReviewGone(old)
    }

    private fun launch(label: String, run: suspend () -> ImportOutcome) {
        job?.cancel()
        move(ImportPhase.Working(label))
        job = scope.launch {
            _phase.value = try {
                when (val step = run().toStep()) {
                    is ImportStep.Review -> ImportPhase.Reviewing(reviewOf(step.content))
                    is ImportStep.Failed -> ImportPhase.Failed(step.failure)
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                ImportPhase.Failed(ImportFailed("Something went wrong: ${e.message}"))
            }
            (_phase.value as? ImportPhase.Reviewing)?.let { onReviewReady(it.review) }
        }
    }
}

/** The app-wide import flow for [graph]. */
fun createImportState(
    graph: com.recipeapp.app.AppGraph, scope: CoroutineScope,
    onReviewReady: (ReviewState) -> Unit = {}, onReviewGone: (ReviewState) -> Unit = {},
): ImportState {
    val service = graph.importService
    fun reviewOf(content: ReviewContent) = ReviewState(
        content, graph.repository, scope, service::retry, graph.pageRenderer,
        onDeviceAvailable = service.hasOnDevice, cloudKeyPresent = { graph.keyVault.hasKey() },
        reimport = service::import, cropper = graph.cropper,
    )
    return ImportState(scope, service::import, service::retry, onReviewReady, onReviewGone, ::reviewOf)
}
