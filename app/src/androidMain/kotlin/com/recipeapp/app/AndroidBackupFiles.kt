package com.recipeapp.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.recipeapp.app.backup.BackupFiles
import com.recipeapp.app.backup.PickedBackup
import com.recipeapp.core.backup.BackupException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.io.Sink
import kotlinx.io.asSink
import kotlinx.io.buffered
import kotlinx.io.files.Path
import java.io.File
import java.io.FileNotFoundException

/** Largest backup we copy in, counted on the bytes read. */
private const val MAX_BACKUP_BYTES = 4L * 1024 * 1024 * 1024

/**
 * Backups through the system document picker (the hosting activity must have called `ActivityResults.install`).
 * A backup is streamed, never held in memory: saved straight to the document, and copied to the cache to be read.
 */
class AndroidBackupFiles(
    private val context: Context,
    private val createDocument: suspend (String) -> Uri? = ActivityResults::createDocument,
    private val openDocument: suspend (Array<String>) -> Uri? = ActivityResults::openDocument,
    private val maxBytes: Long = MAX_BACKUP_BYTES,
) : BackupFiles {
    override suspend fun save(suggestedName: String, write: (Sink) -> Unit): Boolean {
        val uri = createDocument(suggestedName) ?: return false
        // Before the try: a refused address must not be written to, nor deleted by the cleanup.
        if (!isForeignContent(context, uri)) throw BackupException("The backup couldn't be saved there.")
        try {
            withContext(Dispatchers.IO) {
                val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw FileNotFoundException("$uri")
                out.asSink().buffered().use(write)
            }
        } catch (e: Throwable) {
            // Half a backup is worse than none: it looks like one.
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.onFailure(e::addSuppressed)
            }
            throw e
        }
        return true
    }

    override suspend fun pick(): PickedBackup? {
        val uri = openDocument(arrayOf("application/zip", "application/octet-stream")) ?: return null
        if (!isForeignContent(context, uri)) throw BackupException("That file couldn't be opened.")
        // A copy left by a restore that the system cut short is cleared here; only one restore runs at a time.
        val dir = File(context.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        val copy = File.createTempFile("backup", ".zip", dir)
        var handedOver = false
        try {
            withContext(Dispatchers.IO) {
                val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException("$uri")
                input.use {
                    copy.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > maxBytes) throw BackupException("That file is too large to be a backup from this app.")
                            out.write(buffer, 0, n)
                        }
                    }
                }
            }
            handedOver = true
        } finally {
            if (!handedOver) copy.delete()
        }
        return object : PickedBackup {
            override val path = Path(copy.absolutePath)
            override fun close() { copy.delete() }
        }
    }
}
