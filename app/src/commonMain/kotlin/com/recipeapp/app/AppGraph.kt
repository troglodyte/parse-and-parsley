package com.recipeapp.app

import com.recipeapp.app.backup.BackupFiles
import com.recipeapp.core.backup.BackupService
import com.recipeapp.core.data.Clock
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.data.ShoppingRepository
import com.recipeapp.core.files.ImageStore
import com.recipeapp.core.importing.ConsentPolicy
import com.recipeapp.core.importing.ImportService
import com.recipeapp.core.importing.KeyTester
import com.recipeapp.core.importing.KeyVault
import com.recipeapp.app.consent.ConsentBroker
import com.recipeapp.app.drafts.DraftStore
import com.recipeapp.app.importing.DocumentScanner
import com.recipeapp.app.importing.FilePicker
import com.recipeapp.app.importing.ImagePicker
import com.recipeapp.core.importing.ImageCropper
import com.recipeapp.core.importing.ImageScaler
import com.recipeapp.app.share.Sharer
import com.recipeapp.core.importing.PdfPageRenderer
import io.ktor.client.HttpClient

/** A developer action shown on the Library screen (desktop harness only). [run] returns a one-line result. */
class DebugAction(val label: String, val run: suspend () -> String)

/**
 * The app's wiring, built once per platform (see `createDesktopGraph`, `createAndroidGraph`) and handed to the UI.
 * No DI framework: screens take what they need from here when their state holder is created.
 */
class AppGraph(
    val repository: RecipeRepository,
    val shopping: ShoppingRepository,
    val images: ImageStore,
    val importService: ImportService,
    val keyVault: KeyVault,
    val consent: ConsentPolicy,
    val clock: Clock,
    val http: HttpClient,
    val sharer: Sharer,
    val consentBroker: ConsentBroker,
    val filePicker: FilePicker,
    val backup: BackupService,
    val backupFiles: BackupFiles,
    /** Where unsaved work is kept. */
    val drafts: DraftStore,
    /** Renders PDF pages for the review screen's source panel; null = show no pages. */
    val pageRenderer: PdfPageRenderer? = null,
    val debugActions: List<DebugAction> = emptyList(),
    /** Camera import; null (desktop) shows the Camera entry disabled. */
    val documentScanner: DocumentScanner? = null,
    /** Image import from the gallery; null (desktop) shows the Images entry disabled. */
    val imagePicker: ImagePicker? = null,
    /** Cuts a rectangle out of an image for "Crop to one recipe" and "Set as recipe main image"; null hides those buttons. */
    val cropper: ImageCropper? = null,
    /** Shrinks photos added to a recipe; without it or [imagePicker] (desktop) none can be added. */
    val scaler: ImageScaler? = null,
) {
    /** Key checks use the same model as imports (`KeyTester`'s own default differs). */
    val keyTester = KeyTester(http, ImportService.DEFAULT_CLOUD_MODEL)
}
