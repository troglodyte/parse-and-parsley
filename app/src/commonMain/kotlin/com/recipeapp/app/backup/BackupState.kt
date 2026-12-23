package com.recipeapp.app.backup

import com.recipeapp.app.AppGraph
import com.recipeapp.app.ui.formatDate
import com.recipeapp.core.backup.BackupException
import com.recipeapp.core.backup.BackupSummary
import com.recipeapp.core.backup.RestorePlan
import com.recipeapp.core.backup.RestoreResult
import com.recipeapp.core.data.Clock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.Sink
import kotlinx.io.files.Path
import kotlin.coroutines.cancellation.CancellationException

sealed interface BackupPhase {
    data object Idle : BackupPhase
    data class Working(val label: String) : BackupPhase
    /** Waiting for the user to [BackupState.confirm] or [BackupState.cancel] the restore. */
    data class Confirming(val plan: RestorePlan) : BackupPhase
    data class Done(val message: String) : BackupPhase
    data class Failed(val message: String) : BackupPhase

    /** A backup or restore is under way; another can't be started. */
    val busy: Boolean get() = this is Working || this is Confirming
}

/**
 * Saving and restoring backups. Lives as long as the app is open, so leaving Settings doesn't cut either off.
 * [write], [plan] and [restore] are `BackupService`'s calls; they block.
 */
class BackupState(
    private val scope: CoroutineScope,
    private val files: BackupFiles,
    private val write: (Sink) -> BackupSummary,
    private val plan: (Path) -> RestorePlan,
    private val restore: (Path, RestorePlan) -> RestoreResult,
    private val clock: Clock,
    private val io: CoroutineDispatcher,
) {
    private val _phase = MutableStateFlow<BackupPhase>(BackupPhase.Idle)
    val phase: StateFlow<BackupPhase> = _phase

    private var answer: CompletableDeferred<Boolean>? = null

    fun save() = start("Saving your backup…") {
        attempt("The backup could not be saved.") {
            var summary: BackupSummary? = null
            val name = "parse-and-parsley-backup-${formatDate(clock.nowMillis())}.zip"
            if (files.save(name) { summary = write(it) }) BackupPhase.Done(savedMessage(checkNotNull(summary)))
            else BackupPhase.Idle
        }
    }

    /** Picks a backup, shows what it would change, and restores it once [confirm]ed. */
    fun restore() = start("Opening the backup…") {
        var picked: PickedBackup? = null
        try {
            var planned: RestorePlan? = null
            val opened = attempt("The backup could not be opened.") {
                val file = files.pick() ?: return@attempt BackupPhase.Idle
                picked = file
                val p = withContext(io) { plan(file.path) }
                if (p.isEmpty) BackupPhase.Done(nothingToRestore(p))
                else { planned = p; BackupPhase.Confirming(p) }
            }
            val p = planned ?: return@start opened
            val choice = CompletableDeferred<Boolean>()
            answer = choice
            _phase.value = opened
            if (!choice.await()) return@start BackupPhase.Idle
            _phase.value = BackupPhase.Working("Restoring…")
            attempt("The backup could not be restored.") {
                val result = withContext(io) { restore(checkNotNull(picked).path, p) }
                BackupPhase.Done(restoredMessage(result))
            }
        } finally {
            answer = null
            picked?.close()
        }
    }

    fun confirm() { answer?.complete(true) }

    fun cancel() { answer?.complete(false) }

    private fun start(label: String, work: suspend () -> BackupPhase) {
        if (_phase.value.busy) return
        _phase.value = BackupPhase.Working(label)
        scope.launch {
            try {
                _phase.value = work()
            } catch (e: CancellationException) {
                _phase.value = BackupPhase.Idle
                throw e
            }
        }
    }

    /** Turns a failure of [block] into a message: the backup's own words, or [failure]. */
    private suspend fun attempt(failure: String, block: suspend () -> BackupPhase): BackupPhase = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: BackupException) {
        BackupPhase.Failed(e.message ?: failure)
    } catch (e: Exception) {
        BackupPhase.Failed(failure)
    }
}

fun createBackupState(graph: AppGraph, scope: CoroutineScope): BackupState = BackupState(
    scope, graph.backupFiles, graph.backup::write, graph.backup::plan, graph.backup::restore, graph.clock, Dispatchers.IO,
)

private fun count(n: Int, one: String, many: String = "${one}s") = "$n ${if (n == 1) one else many}"

private fun savedMessage(s: BackupSummary): String {
    val saved = "Saved ${count(s.recipes, "recipe")}."
    if (s.missingFiles == 0) return saved
    val missing = if (s.missingFiles == 1) "1 image was missing from this device and isn't in the backup."
    else "${s.missingFiles} images were missing from this device and aren't in the backup."
    return "$saved $missing"
}

private fun nothingToRestore(p: RestorePlan) =
    if (p.unchanged == 0) "There are no recipes to restore in this backup."
    else "Nothing to restore: this device already has everything in this backup."

private fun restoredMessage(r: RestoreResult): String {
    val parts = mutableListOf<String>()
    if (r.added > 0 && r.replaced > 0) parts += "Added ${count(r.added, "recipe")} and updated ${r.replaced}."
    else if (r.added > 0) parts += "Added ${count(r.added, "recipe")}."
    else if (r.replaced > 0) parts += "Updated ${count(r.replaced, "recipe")}."
    if (r.shoppingLines > 0) parts += "Brought back ${count(r.shoppingLines, "shopping list line")}."
    if (r.corrections > 0) parts += "Updated ${count(r.corrections, "shopping category", "shopping categories")}."
    if (parts.isEmpty()) parts += "Nothing changed: the recipes here are already as new or newer."
    if (r.missingFiles > 0) {
        parts += if (r.missingFiles == 1) "1 image was missing from the backup."
        else "${r.missingFiles} images were missing from the backup."
    }
    return parts.joinToString(" ")
}

/** What confirming [p] will do, in words. */
fun describePlan(p: RestorePlan): String {
    val parts = mutableListOf<String>()
    if (p.add.isNotEmpty()) parts += "Adds ${count(p.add.size, "recipe")}."
    if (p.replace.isNotEmpty()) {
        // "Adds 12 recipes. Replaces 3 …" needs no second "recipes"; on its own it does.
        val what = if (p.add.isEmpty()) count(p.replace.size, "recipe") else "${p.replace.size}"
        val newer = if (p.replace.size == 1) "a newer version" else "newer versions"
        parts += "Replaces $what with $newer from the backup."
    }
    if (p.shoppingLines > 0) parts += "Brings back ${count(p.shoppingLines, "shopping list line")}."
    if (p.corrections > 0) parts += "Updates ${count(p.corrections, "shopping category", "shopping categories")}."
    if (p.unchanged > 0) parts += if (p.unchanged == 1) "1 stays as it is." else "${p.unchanged} stay as they are."
    return parts.joinToString(" ")
}
