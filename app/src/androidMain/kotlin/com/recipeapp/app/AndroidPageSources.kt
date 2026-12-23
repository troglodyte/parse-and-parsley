package com.recipeapp.app

import android.content.Context
import android.net.Uri
import androidx.activity.ComponentActivity
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.recipeapp.app.importing.DocumentScanner
import com.recipeapp.app.importing.ImagePicker
import com.recipeapp.app.importing.PageIntake
import com.recipeapp.app.importing.PickResult
import com.recipeapp.app.importing.ShareIntake
import com.recipeapp.core.importing.PdfPageRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * Gallery / screenshot picker: the system photo picker, images only, through [ActivityResults]. The picker enforces the
 * page limit on API 33+; before that it doesn't, so more than [PdfPageRenderer.MAX_PAGES] picks are refused here, not cut.
 */
class AndroidImagePicker(private val context: Context) : ImagePicker {
    override suspend fun pick(): PickResult? {
        val uris = ActivityResults.pickImages()
        if (uris.isEmpty()) return null
        // Same foreign-provider check and size cap as shared files, plus the page and total-size limits.
        return withContext(Dispatchers.IO) { PageIntake.collect(uris, "selected") { readPicked(context, it)?.bytes } }
    }
}

/**
 * ML Kit Document Scanner (Play services): edge detection, perspective fix, multi-page, with gallery import inside the
 * scanner. If Play services or the scanner module can't start (no Play, module not downloaded, offline first use),
 * falls back to [fallback], the gallery picker. Returns null when the user cancels.
 */
class AndroidDocumentScanner(private val context: Context, private val fallback: ImagePicker) : DocumentScanner {
    override suspend fun scan(): PickResult? {
        val activity = context as? ComponentActivity ?: return fallback.pick()
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(PdfPageRenderer.MAX_PAGES)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        val sender = suspendCancellableCoroutine<android.content.IntentSender?> { cont ->
            GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
                .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                .addOnCanceledListener { if (cont.isActive) cont.resume(null) }
        } ?: return fallback.pick()
        val result = ActivityResults.scan(androidx.activity.result.IntentSenderRequest.Builder(sender).build()) ?: return null
        val uris = GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pages?.map { it.imageUri } ?: return null
        if (uris.isEmpty()) return null
        return withContext(Dispatchers.IO) {
            try { PageIntake.collect(uris, "scanned") { readScannerPage(context, it) } }
            finally { uris.forEach { discardScannerPage(context, it) } } // our private copies: gone once read, or refused
        }
    }
}

/**
 * The scanner hands back a `file:` URI under this app's cache directory (the convention for ML Kit's page files is not
 * documented, so anything outside [Context.getCacheDir] is refused). The canonical path must lie inside it, which rules
 * out `..` and symlinks pointing elsewhere. Anything else is treated like a foreign `content://` URI. Reads are bounded.
 */
internal fun readScannerPage(context: Context, uri: Uri): ByteArray? {
    if (uri.scheme.equals("file", ignoreCase = true)) {
        val file = scannerFile(context, uri) ?: return null
        return file.inputStream().use { input -> ShareIntake.readBounded { input.read(it) } }
    }
    return readPicked(context, uri)?.bytes
}

/** Deletes the scanner's page file for [uri] if it is one of ours (same rule as [readScannerPage]); never anything else. */
internal fun discardScannerPage(context: Context, uri: Uri) {
    if (uri.scheme.equals("file", ignoreCase = true)) scannerFile(context, uri)?.delete()
}

private fun scannerFile(context: Context, uri: Uri): File? {
    val file = File(uri.path ?: return null).canonicalFile
    val root = context.cacheDir.canonicalPath + File.separator
    return file.takeIf { it.path.startsWith(root) && it.isFile }
}
