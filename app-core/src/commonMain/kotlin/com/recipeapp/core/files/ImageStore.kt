package com.recipeapp.core.files

import kotlinx.io.Sink
import kotlinx.io.Source
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.io.write

/** The folders a restore puts a replaced recipe's files in, at the start of a path below the recipe's folder. */
internal val RESTORED_PREFIX = Regex("^(restored-\\d+(-\\d+)?/)+")

/**
 * Files that belong to recipes (hero image, import snapshots), under [root] as `<recipeId>/<name>`.
 * Methods return and accept paths relative to [root], so the database never holds an absolute path.
 */
class ImageStore(private val root: Path) {
    constructor(root: String) : this(Path(root))

    /** [name] may contain `/` for subfolders, e.g. `snapshot/page-1.png`. Returns the relative path. */
    fun write(recipeId: String, name: String, bytes: ByteArray): String =
        writeStream(recipeId, name) { it.write(bytes) }

    /** [write] for a file too large to hold in memory: [content] fills it. */
    fun writeStream(recipeId: String, name: String, content: (Sink) -> Unit): String {
        require(".." !in name.split('/') && !name.startsWith("/")) { "bad file name: $name" }
        val relative = "$recipeId/$name"
        val target = Path(root, relative)
        target.parent?.let { SystemFileSystem.createDirectories(it) }
        SystemFileSystem.sink(target).buffered().use(content)
        return relative
    }

    fun read(relativePath: String): ByteArray? = source(relativePath)?.use { it.readByteArray() }

    /** The file's content as a stream the caller closes, or null if there is no such file. */
    fun source(relativePath: String): Source? {
        val p = Path(root, relativePath)
        if (SystemFileSystem.metadataOrNull(p)?.isRegularFile != true) return null
        return SystemFileSystem.source(p).buffered()
    }

    fun exists(relativePath: String): Boolean = SystemFileSystem.exists(Path(root, relativePath))

    /**
     * Removes one file (a no-op if it is missing) and any folders that leaves empty. Same path rules as [write].
     */
    fun delete(relativePath: String) {
        require(".." !in relativePath.split('/') && !relativePath.startsWith("/")) { "bad file name: $relativePath" }
        val p = Path(root, relativePath)
        if (SystemFileSystem.exists(p)) SystemFileSystem.delete(p)
        var folder = relativePath.substringBeforeLast('/', "")
        while (folder.isNotEmpty()) {
            val dir = Path(root, folder)
            if (SystemFileSystem.metadataOrNull(dir)?.isDirectory == true) {
                if (SystemFileSystem.list(dir).isNotEmpty()) return
                SystemFileSystem.delete(dir)
            }
            folder = folder.substringBeforeLast('/', "")
        }
    }

    fun deleteRecipe(recipeId: String) {
        deleteRecursively(Path(root, recipeId))
    }

    private fun deleteRecursively(path: Path) {
        if (!SystemFileSystem.exists(path)) return
        if (SystemFileSystem.metadataOrNull(path)?.isDirectory == true) {
            SystemFileSystem.list(path).forEach { deleteRecursively(it) }
        }
        SystemFileSystem.delete(path)
    }
}
