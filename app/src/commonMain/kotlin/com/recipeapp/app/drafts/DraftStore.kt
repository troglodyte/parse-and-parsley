package com.recipeapp.app.drafts

import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.io.write

private const val JSON_NAME = "draft.json"
private const val JSON_TEMP = "draft.json.tmp"

/** The only names a draft may refer to, so a damaged or edited JSON can't reach outside the folder. */
private val BINARY_NAME = Regex("[0-9a-f-]{1,64}\\.bin")

/**
 * The one unfinished draft, in a private [folder] outside the recipe images and the backups: `draft.json` plus one
 * file per picture or PDF. Writes and deletes run off the caller's thread, one at a time and in the order asked, so
 * a write asked for before a delete can't bring the draft back. A failed write leaves the previous draft readable.
 */
class DraftStore(folder: String) {
    private val folder = Path(folder)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    /** What is already on disk, by array identity, so unchanged pictures are not written again. Queue only. */
    private val written = HashMap<ByteArray, String>()

    /** The stored draft, or null. A draft that can't be read whole is removed. */
    fun read(): Draft? {
        var out: Draft? = null
        await(queue { out = load() })
        return out
    }

    fun write(draft: Draft): Job = queue { store(draft) }

    fun clear(): Job = queue { wipe() }

    /** Blocks until everything asked for so far is on disk. */
    fun await() = await(queue {})

    private fun await(job: Job) = runBlocking { job.join() }

    /** A disk that is full or unwritable must not take the app, or what the user typed, down with it. */
    private fun queue(op: () -> Unit): Job = scope.launch {
        try { op() } catch (e: Exception) { println("Draft storage failed: ${e.message}") }
    }

    private fun load(): Draft? {
        val json = Path(folder, JSON_NAME)
        if (!SystemFileSystem.exists(json)) { wipe(); return null } // files of a write that never finished
        return try {
            val loaded = HashMap<String, ByteArray>()
            val draft = decodeDraft(readFile(json).decodeToString()) { name ->
                require(BINARY_NAME.matches(name)) { "bad file name: $name" }
                loaded.getOrPut(name) { readFile(Path(folder, name)) }
            }
            written.clear()
            loaded.forEach { (name, bytes) -> written[bytes] = name }
            draft
        } catch (e: Exception) {
            wipe()
            null
        }
    }

    @OptIn(ExperimentalUuidApi::class)
    private fun store(draft: Draft) {
        SystemFileSystem.createDirectories(folder)
        val used = HashMap<ByteArray, String>()
        val fresh = mutableListOf<String>()
        try {
            // The files go first, under new names; the JSON that refers to them is swapped in whole afterwards.
            val json = encodeDraft(draft) { bytes ->
                used.getOrPut(bytes) {
                    written[bytes]?.takeIf { SystemFileSystem.exists(Path(folder, it)) }
                        ?: "${Uuid.random()}.bin".also { fresh += it; writeFile(Path(folder, it), bytes) }
                }
            }
            val temp = Path(folder, JSON_TEMP)
            writeFile(temp, json.encodeToByteArray())
            SystemFileSystem.atomicMove(temp, Path(folder, JSON_NAME))
        } catch (e: Exception) {
            (fresh + JSON_TEMP).forEach { delete(Path(folder, it)) }
            throw e
        }
        written.clear()
        written.putAll(used)
        val keep = used.values.toSet() + JSON_NAME
        SystemFileSystem.list(folder).filter { it.name !in keep }.forEach(::delete)
    }

    private fun wipe() {
        written.clear()
        if (!SystemFileSystem.exists(folder)) return
        delete(Path(folder, JSON_NAME)) // first: without it the rest is only litter
        SystemFileSystem.list(folder).forEach(::delete)
    }

    private fun delete(path: Path) = SystemFileSystem.delete(path, mustExist = false)

    private fun readFile(path: Path) = SystemFileSystem.source(path).buffered().use { it.readByteArray() }

    private fun writeFile(path: Path, bytes: ByteArray) = SystemFileSystem.sink(path).buffered().use { it.write(bytes) }
}
