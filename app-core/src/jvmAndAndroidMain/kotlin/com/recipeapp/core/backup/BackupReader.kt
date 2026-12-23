package com.recipeapp.core.backup

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlinx.io.Sink
import kotlinx.io.files.Path
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

private const val NOT_A_BACKUP = "This file isn't a Parse & Parsley backup."
private const val DAMAGED = "This backup is damaged."
private const val TOO_LARGE = "This backup is too large to restore."

internal class BackupIndex(
    val createdAt: Long,
    /** `updatedAt` by recipe id. */
    val recipes: Map<String, Long>,
    val shopping: ShoppingDto,
)

/**
 * Reads one backup file, which is not trusted: every size is capped on the bytes actually read, and every
 * entry read is checked against its checksum.
 */
internal class BackupReader(file: Path, private val limits: BackupLimits) : Closeable {
    private val zip = ZipFile(file.toString())
    private val entries = HashMap<String, ZipEntry>()
    private var total = 0L

    init {
        try {
            if (zip.size() > limits.entries) throw BackupException(TOO_LARGE)
            for (entry in zip.entries()) {
                if (entries.put(entry.name, entry) != null) throw BackupException(DAMAGED)
            }
        } catch (e: Exception) {
            zip.close()
            throw e
        }
    }

    /** Checks everything but the content of the files, and summarises it. */
    fun index(): BackupIndex {
        val manifest = manifest()
        entries.values.filter { !it.isDirectory && it.name.startsWith(FILE_DIR) }.forEach {
            val path = it.name.removePrefix(FILE_DIR)
            val id = path.substringBefore('/')
            if (!isRecipeId(id) || !isRecipePath(path, id)) throw BackupException(DAMAGED)
        }
        val recipes = entries.keys.filter { it.startsWith(RECIPE_DIR) && !it.endsWith("/") }.associate {
            val id = it.removePrefix(RECIPE_DIR).removeSuffix(".json")
            id to recipe(id).updatedAt
        }
        if (recipes.size != manifest.recipes) throw BackupException(DAMAGED)
        val shopping = backupJson.decodeFromString<ShoppingDto>(text(SHOPPING_ENTRY, limits.jsonBytes))
        return BackupIndex(manifest.createdAt, recipes, shopping)
    }

    /** The recipe with this id, checked: its values are known and its files are inside its own folder. */
    fun recipe(id: String): RecipeDto {
        if (!isRecipeId(id)) throw BackupException(DAMAGED)
        val dto = backupJson.decodeFromString<RecipeDto>(text("$RECIPE_DIR$id.json", limits.jsonBytes))
        if (dto.id != id) throw BackupException(DAMAGED)
        val (recipe, record) = dto.toModel()
        if (!referencedFiles(recipe, record).all { isRecipePath(it, id) }) throw BackupException(DAMAGED)
        return dto
    }

    fun hasFile(path: String): Boolean = entries[FILE_DIR + path]?.isDirectory == false

    fun copyFile(path: String, out: Sink) =
        read(entries.getValue(FILE_DIR + path), limits.fileBytes) { buffer, count -> out.write(buffer, 0, count) }

    private fun manifest(): ManifestDto {
        if (MANIFEST_ENTRY !in entries) throw BackupException(NOT_A_BACKUP)
        val json = backupJson.parseToJsonElement(text(MANIFEST_ENTRY, limits.manifestBytes)) as? JsonObject
        if (json?.get("format")?.jsonPrimitive?.content != FORMAT) throw BackupException(NOT_A_BACKUP)
        // Before decoding the rest, which a later version may have changed.
        val version = json["version"]?.jsonPrimitive?.intOrNull ?: throw BackupException(DAMAGED)
        if (version > VERSION) throw BackupException("This backup was made by a newer version of the app.")
        if (version < 1) throw BackupException(DAMAGED)
        return backupJson.decodeFromJsonElement(ManifestDto.serializer(), json)
    }

    private fun text(name: String, max: Long): String {
        val entry = entries[name] ?: throw BackupException(DAMAGED)
        val out = ByteArrayOutputStream()
        read(entry, max) { buffer, count -> out.write(buffer, 0, count) }
        return out.toByteArray().decodeToString()
    }

    private fun read(entry: ZipEntry, max: Long, consume: (ByteArray, Int) -> Unit) {
        val crc = CRC32()
        var size = 0L
        zip.getInputStream(entry).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                size += count
                total += count
                if (size > max || total > limits.totalBytes) throw BackupException(TOO_LARGE)
                crc.update(buffer, 0, count)
                consume(buffer, count)
            }
        }
        if (crc.value != entry.crc) throw BackupException(DAMAGED)
    }

    override fun close() = zip.close()
}
