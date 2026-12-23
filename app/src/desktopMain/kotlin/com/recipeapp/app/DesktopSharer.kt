package com.recipeapp.app

import com.recipeapp.app.share.Sharer
import com.recipeapp.core.markdown.MarkdownBundle
import kotlinx.io.files.Path
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import javax.swing.JFileChooser

/** Desktop stand-in for a share sheet: text goes to the clipboard; a bundle is written into a folder from [pickFolder]. */
class DesktopSharer(private val pickFolder: () -> File? = ::chooseFolder) : Sharer {
    override fun shareText(title: String, text: String): String {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        return "Copied \"$title\" to the clipboard."
    }

    override fun shareBundle(bundle: MarkdownBundle): String {
        val dir = pickFolder() ?: return "Cancelled."
        bundle.writeToFolder(Path(dir.absolutePath))
        return "Saved ${bundle.markdownName} to ${dir.absolutePath}"
    }
}

private fun chooseFolder(): File? {
    val chooser = JFileChooser().apply {
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        dialogTitle = "Save recipe to folder"
    }
    return if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}
