package com.recipeapp.core.backup

import com.recipeapp.core.data.Clock
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.data.ShoppingRepository
import com.recipeapp.core.data.SystemClock
import com.recipeapp.core.files.ImageStore
import com.recipeapp.core.files.RESTORED_PREFIX
import com.recipeapp.core.model.ImportRecord
import com.recipeapp.core.model.Recipe
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.io.Sink
import kotlinx.io.asOutputStream
import kotlinx.io.files.Path

/** What a backup holds. [missingFiles] counts images the library refers to that are no longer on the device. */
data class BackupSummary(val recipes: Int, val files: Int, val missingFiles: Int)

/**
 * What restoring one backup file would do; nothing has been written yet. [add] and [replace] are recipe ids and are
 * exactly what [BackupService.restore] may touch. [unchanged] counts recipes whose copy here is as new or newer.
 */
data class RestorePlan(
    val createdAt: Long,
    val add: List<String>,
    val replace: List<String>,
    val unchanged: Int,
    /** Shopping lines that would come back; 0 unless this device has no recipes and an empty list. */
    val shoppingLines: Int,
    /** Shopping category corrections that are new here or newer than the ones here. */
    val corrections: Int = 0,
) {
    val isEmpty: Boolean get() = add.isEmpty() && replace.isEmpty() && shoppingLines == 0 && corrections == 0
}

/** What a restore did, counted as it was written. */
data class RestoreResult(
    val added: Int, val replaced: Int, val missingFiles: Int, val shoppingLines: Int = 0, val corrections: Int = 0,
)

/** A backup that can't be used. [message] is written for the user. */
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Writes the whole library to one zip, and merges such a zip back in. All calls block; run them off the main thread. */
class BackupService(
    private val repo: RecipeRepository,
    private val shopping: ShoppingRepository,
    private val images: ImageStore,
    private val clock: Clock = SystemClock,
) {
    /** Lowered by tests. */
    internal var limits = BackupLimits()

    /** Streams a backup to [out], which the caller closes. */
    fun write(out: Sink): BackupSummary = reporting("The backup couldn't be written.") {
        var missing = 0
        val files = mutableListOf<String>()
        val recipes = repo.updateTimes().keys.sorted().mapNotNull { id ->
            val (recipe, record) = repo.getWithImportRecord(id) ?: return@mapNotNull null
            val referenced = referencedFiles(recipe, record)
            // A path restore would refuse is left out altogether.
            val usable = referenced.filter { isRecipePath(it, id) }
            val present = usable.filter(images::exists)
            missing += referenced.size - present.size
            files += present
            val dto = recipe.copy(
                heroImage = recipe.heroImage?.takeIf { it in usable }, photos = recipe.photos.filter { it in usable },
                rating = recipe.rating.coerceIn(0, 5),
            ).toDto(record?.copy(snapshotFiles = record.snapshotFiles.filter { it in usable }))
            id to backupJson.encodeToString(dto).encodeToByteArray()
        }
        val lists = ShoppingDto(shopping.storedLines().map { it.toDto() }, shopping.corrections().map { it.toDto() })
        var written = 0
        BackupWriter(out.asOutputStream(), limits).use { zip ->
            val manifest = ManifestDto(FORMAT, VERSION, clock.nowMillis(), recipes.size)
            zip.json(MANIFEST_ENTRY, backupJson.encodeToString(manifest).encodeToByteArray(), limits.manifestBytes)
            recipes.forEach { (id, json) -> zip.json("$RECIPE_DIR$id.json", json) }
            zip.json(SHOPPING_ENTRY, backupJson.encodeToString(lists).encodeToByteArray())
            files.forEach { path ->
                // Null when it was deleted since it was listed above.
                val source = images.source(path)
                if (source == null) missing++ else source.use { zip.file(FILE_DIR + path, it); written++ }
            }
        }
        out.flush()
        BackupSummary(recipes.size, written, missing)
    }

    /** Reads and checks [file] without changing anything. Throws [BackupException] if it can't be used. */
    fun plan(file: Path): RestorePlan = reporting(CANT_READ) {
        val index = BackupReader(file, limits).use { it.index() }
        val local = repo.updateTimes()
        val (add, newer) = index.recipes.keys.sorted()
            .filter { id -> local[id]?.let { index.recipes.getValue(id) > it } ?: true }
            .partition { it !in local }
        RestorePlan(
            createdAt = index.createdAt,
            add = add,
            replace = newer,
            unchanged = index.recipes.size - add.size - newer.size,
            shoppingLines = if (isUnused()) index.shopping.lines.size else 0,
            corrections = shopping.corrections().associate { it.ingredientKey to it.updatedAt }.let { here ->
                index.shopping.corrections.count { c -> here[c.ingredientKey]?.let { c.updatedAt > it } ?: true }
            },
        )
    }

    /** Applies [plan], made from the same [file]. On any failure the library is as it was. Throws [BackupException]. */
    fun restore(file: Path, plan: RestorePlan): RestoreResult = reporting(CANT_RESTORE) {
        BackupReader(file, limits).use { backup ->
            val index = backup.index()
            val extracted = mutableListOf<String>()
            var committed = false
            val outcome = try {
                val staged = (plan.add + plan.replace).distinct().mapNotNull { id ->
                    val updatedAt = index.recipes[id] ?: throw BackupException("The backup file has changed. Try again.")
                    if (isAsNew(id, updatedAt)) null else extract(backup, id, extracted)
                }
                commit(staged, index.shopping, plan).also { committed = true }
            } finally {
                if (!committed) delete(extracted.asReversed())
            }
            delete(outcome.stale)
            outcome.result
        }
    }

    /** A recipe from the backup whose files are on disk, with its paths pointing at them. */
    private class Staged(val recipe: Recipe, val record: ImportRecord?, val files: Set<String>, val missing: Int)

    private class Outcome(val result: RestoreResult, val stale: Collection<String>)

    /** Writes the recipe's files, noting each in [extracted] before it is written. */
    private fun extract(backup: BackupReader, id: String, extracted: MutableList<String>): Staged {
        val (recipe, record) = backup.recipe(id).toModel()
        val moved = newPaths(id, referencedFiles(recipe, record)).toMutableMap()
        var missing = 0
        moved.toList().forEach { (from, to) ->
            if (backup.hasFile(from)) {
                extracted += to
                images.writeStream(id, to.removePrefix("$id/")) { backup.copyFile(from, it) }
            } else if (images.exists(from)) {
                moved[from] = from // it was lost where the backup was made, but not here
            } else {
                missing++
            }
        }
        return Staged(
            recipe.copy(heroImage = recipe.heroImage?.let(moved::getValue), photos = recipe.photos.map(moved::getValue)),
            record?.copy(snapshotFiles = record.snapshotFiles.map(moved::getValue)),
            moved.values.toSet(),
            missing,
        )
    }

    /**
     * Where each of a recipe's files goes. They keep their paths unless that could overwrite something: then they
     * all go into a folder of their own, so that what is there now stays whole until the database says otherwise.
     */
    private fun newPaths(id: String, paths: Set<String>): Map<String, String> {
        if (repo.updateTime(id) == null && paths.none(images::exists)) return paths.associateWith { it }
        val base = "$id/restored-${clock.nowMillis()}"
        val folder = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base-$it" }.first { !images.exists(it) }
        val taken = mutableSetOf<String>()
        return paths.associateWith { path ->
            val name = path.removePrefix("$id/").replace(RESTORED_PREFIX, "")
            var target = "$folder/$name"
            var n = 1
            while (!taken.add(target)) target = "$folder/${n++}/$name"
            target
        }
    }

    private fun commit(staged: List<Staged>, lists: ShoppingDto, plan: RestorePlan): Outcome = repo.inTransaction {
        // Asked before any recipe goes in.
        val addLines = plan.shoppingLines > 0 && isUnused()
        var added = 0
        var replaced = 0
        var missing = 0
        val stale = mutableListOf<String>()
        for (incoming in staged) {
            val id = incoming.recipe.id
            val local = repo.getWithImportRecord(id)
            val localFiles = local?.let { referencedFiles(it.first, it.second) }.orEmpty()
            if (local != null && local.first.updatedAt >= incoming.recipe.updatedAt) {
                stale += incoming.files - localFiles
                continue
            }
            repo.restore(incoming.recipe, incoming.record)
            stale += (localFiles - incoming.files).filter { isRecipePath(it, id) }
            missing += incoming.missing
            if (local == null) added++ else replaced++
        }
        if (addLines) lists.lines.forEach { shopping.restoreLine(it.toModel()) }
        val corrected = lists.corrections.count { shopping.restoreCorrection(it.toModel()) }
        Outcome(RestoreResult(added, replaced, missing, if (addLines) lists.lines.size else 0, corrected), stale)
    }

    private fun isAsNew(id: String, updatedAt: Long): Boolean = repo.updateTime(id)?.let { it >= updatedAt } ?: false

    /** No recipes and nothing on the list: only then do a backup's shopping lines come back. */
    private fun isUnused(): Boolean = repo.updateTimes().isEmpty() && shopping.storedLines().isEmpty()

    /**
     * Best effort: a file that can't be deleted is only left over, and must not turn a finished restore into a
     * failed one, or hide why an unfinished one failed.
     */
    private fun delete(paths: Collection<String>) {
        paths.forEach {
            try {
                images.delete(it)
            } catch (e: IOException) {
                System.err.println("Couldn't delete $it: $e")
            }
        }
    }

    /** Turns any failure into a [BackupException] carrying [message]; cancellation passes through. */
    private fun <T> reporting(message: String, block: () -> T): T = try {
        block()
    } catch (e: BackupException) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw BackupException(message, e)
    } catch (e: StackOverflowError) {
        // JSON nested absurdly deeply.
        throw BackupException(message, e)
    }

    private companion object {
        const val CANT_READ = "This backup couldn't be read. It may be damaged, or not a backup at all."
        const val CANT_RESTORE = "The backup couldn't be restored. Nothing was changed."
    }
}
