package com.recipeapp.app

import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.recipeapp.core.importing.PdfPageRenderer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ConcurrentHashMap

/**
 * System pickers and the document scanner, as suspend calls that survive the activity being recreated.
 *
 * The hosting activity calls [install] from `onCreate` (before it is STARTED), which registers every launcher under a
 * fixed key. The registry then re-delivers a result that arrived while the activity was being recreated, and it lands
 * here, in a process-level map of pending requests, not in a callback tied to one activity instance. A caller awaits its
 * [CompletableDeferred]; if the caller is cancelled the request is dropped. Process death loses the pending request
 * (nothing awaits it any more) and a late result with no request is ignored, never a crash.
 */
object ActivityResults {
    private const val OPEN_DOCUMENT = "recipe-open-document"
    private const val CREATE_DOCUMENT = "recipe-create-backup"
    private const val PICK_IMAGES = "recipe-pick-images"
    private const val SCAN = "recipe-scan-pages"

    private class Launchers(
        val openDocument: ActivityResultLauncher<Array<String>>,
        val createDocument: ActivityResultLauncher<String>,
        val pickImages: ActivityResultLauncher<PickVisualMediaRequest>,
        val scan: ActivityResultLauncher<IntentSenderRequest>,
    )

    private val pending = ConcurrentHashMap<String, CompletableDeferred<Any?>>()
    @Volatile private var launchers: Launchers? = null

    /** Registers the launchers for [activity]. Call from `onCreate`, every time the activity is created. */
    fun install(activity: ComponentActivity) {
        val registry = activity.activityResultRegistry
        val maxImages = if (Build.VERSION.SDK_INT >= 33) minOf(PdfPageRenderer.MAX_PAGES, MediaStore.getPickImagesMaxLimit()) else PdfPageRenderer.MAX_PAGES
        launchers = Launchers(
            registry.register(OPEN_DOCUMENT, activity, ActivityResultContracts.OpenDocument()) { deliver(OPEN_DOCUMENT, it) },
            registry.register(CREATE_DOCUMENT, activity, ActivityResultContracts.CreateDocument("application/zip")) { deliver(CREATE_DOCUMENT, it) },
            registry.register(PICK_IMAGES, activity, ActivityResultContracts.PickMultipleVisualMedia(maxImages.coerceAtLeast(2))) { deliver(PICK_IMAGES, it) },
            registry.register(SCAN, activity, ActivityResultContracts.StartIntentSenderForResult()) { deliver(SCAN, it) },
        )
    }

    private fun deliver(key: String, result: Any?) { pending.remove(key)?.complete(result) }

    /** The picked document, or null when cancelled or no activity is installed. */
    suspend fun openDocument(mimeTypes: Array<String>): Uri? =
        await(OPEN_DOCUMENT) { it.openDocument.launch(mimeTypes) } as Uri?

    /** A new zip document named [suggestedName] (or what the user typed), or null when cancelled or no activity is installed. */
    suspend fun createDocument(suggestedName: String): Uri? =
        await(CREATE_DOCUMENT) { it.createDocument.launch(suggestedName) } as Uri?

    /** The picked images in order (possibly more than the page limit before API 33; the caller checks), empty when cancelled. */
    @Suppress("UNCHECKED_CAST")
    suspend fun pickImages(): List<Uri> =
        (await(PICK_IMAGES) { it.pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } as List<Uri>?).orEmpty()

    /** The scanner's activity result, or null when no activity is installed. */
    suspend fun scan(request: IntentSenderRequest): ActivityResult? =
        await(SCAN) { it.scan.launch(request) } as ActivityResult?

    private suspend fun await(key: String, launch: (Launchers) -> Unit): Any? {
        val l = launchers ?: return null
        val request = CompletableDeferred<Any?>()
        pending.put(key, request)?.cancel(CancellationException("Replaced by a newer request"))
        try {
            launch(l)
            return request.await()
        } catch (e: IllegalStateException) { // activity already destroyed: treat as cancelled
            return null
        } finally {
            pending.remove(key, request)
        }
    }
}
