package com.recipeapp.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.recipeapp.app.share.Sharer
import com.recipeapp.core.markdown.MarkdownBundle
import kotlinx.io.files.Path
import java.io.File

/**
 * Android share sheet. Text goes as `EXTRA_TEXT`; a bundle is written under `cache/share/` and sent as
 * `.md` + image content URIs through the app's FileProvider (authority `<package>.fileprovider`, declared in androidApp).
 */
class AndroidSharer(private val context: Context) : Sharer {
    override fun shareText(title: String, text: String): String? {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, text)
        launch(Intent.createChooser(send, title))
        return null // the share sheet is the feedback
    }

    override fun shareBundle(bundle: MarkdownBundle): String? {
        val dir = File(context.cacheDir, "share").apply { deleteRecursively(); mkdirs() }
        bundle.writeToFolder(Path(dir.absolutePath))
        val files = bundle.entries().keys.map { File(dir, it) }
        val uris = ArrayList<Uri>(files.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) })
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        launch(Intent.createChooser(send, bundle.markdownName).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        return null
    }

    private fun launch(intent: Intent) = context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
