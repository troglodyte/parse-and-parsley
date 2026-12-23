package com.recipeapp.app

import com.recipeapp.app.importing.FilePicker
import com.recipeapp.app.importing.PickedFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/** AWT file dialog. Reads the chosen file on the IO dispatcher. */
class DesktopFilePicker : FilePicker {
    override suspend fun pick(): PickedFile? {
        val file = withContext(Dispatchers.Swing) {
            val dialog = FileDialog(null as Frame?, "Choose a recipe file (PDF, Markdown or zip)", FileDialog.LOAD)
            dialog.isVisible = true
            dialog.file?.let { File(dialog.directory, it) }
        } ?: return null
        return withContext(Dispatchers.IO) { PickedFile(file.name, file.readBytes()) }
    }
}
