package com.recipeapp.core.backup

import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.io.Source

private const val TOO_LARGE = "The library is too large to back up."

/** Writes the entries of a backup to [out], refusing any that [BackupReader] would refuse. */
internal class BackupWriter(private val out: OutputStream, private val limits: BackupLimits) {
    // Closing the zip releases its compressor; the underlying stream stays the caller's.
    private val zip = ZipOutputStream(object : FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun close() = out.flush()
    })
    private var total = 0L
    private var entries = 0

    fun json(name: String, content: ByteArray, max: Long = limits.jsonBytes) {
        if (content.size > max) throw BackupException(TOO_LARGE)
        start(name, Deflater.DEFAULT_COMPRESSION)
        add(content, content.size)
        zip.closeEntry()
    }

    fun file(name: String, content: Source) {
        // Photos and PDFs are compressed already.
        start(name, Deflater.BEST_SPEED)
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        while (true) {
            val count = content.readAtMostTo(buffer)
            if (count < 0) break
            size += count
            if (size > limits.fileBytes) throw BackupException("A file in the library is too large to back up.")
            add(buffer, count)
        }
        zip.closeEntry()
    }

    fun <T> use(body: (BackupWriter) -> T): T = zip.use { body(this) }

    private fun start(name: String, level: Int) {
        if (++entries > limits.entries) throw BackupException(TOO_LARGE)
        zip.setLevel(level)
        zip.putNextEntry(ZipEntry(name))
    }

    private fun add(bytes: ByteArray, count: Int) {
        total += count
        if (total > limits.totalBytes) throw BackupException(TOO_LARGE)
        zip.write(bytes, 0, count)
    }
}
