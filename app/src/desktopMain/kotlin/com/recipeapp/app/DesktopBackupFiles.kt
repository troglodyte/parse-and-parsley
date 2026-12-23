package com.recipeapp.app

import com.recipeapp.app.backup.BackupFiles
import com.recipeapp.app.backup.PickedBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import kotlinx.io.Sink
import kotlinx.io.asSink
import kotlinx.io.buffered
import kotlinx.io.files.Path
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

private suspend fun chooseFile(title: String, mode: Int, name: String? = null): File? = withContext(Dispatchers.Swing) {
    val dialog = FileDialog(null as Frame?, title, mode)
    if (name != null) dialog.file = name
    dialog.isVisible = true
    dialog.file?.let { File(dialog.directory, it) }
}

/** Backups through AWT file dialogs. */
class DesktopBackupFiles(
    private val chooseTarget: suspend (String) -> File? = { chooseFile("Save a backup", FileDialog.SAVE, it) },
    private val chooseBackup: suspend () -> File? = { chooseFile("Choose a backup (zip)", FileDialog.LOAD) },
) : BackupFiles {
    override suspend fun save(suggestedName: String, write: (Sink) -> Unit): Boolean {
        val target = chooseTarget(suggestedName)?.absoluteFile ?: return false
        withContext(Dispatchers.IO) {
            // Written beside the target and then moved over it, so a failed save keeps an earlier backup whole.
            val temp = File.createTempFile("backup-", ".tmp", target.parentFile)
            try {
                temp.outputStream().asSink().buffered().use(write)
                try {
                    Files.move(temp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temp.toPath(), target.toPath(), REPLACE_EXISTING)
                }
            } finally {
                temp.delete() // already gone when the move worked
            }
        }
        return true
    }

    override suspend fun pick(): PickedBackup? {
        val file = chooseBackup() ?: return null
        return object : PickedBackup {
            override val path = Path(file.absolutePath)
            override fun close() {} // the user's own file
        }
    }
}
