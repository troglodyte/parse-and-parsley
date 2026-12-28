package com.recipeapp.app

import android.content.Context
import android.content.pm.ApplicationInfo
import com.recipeapp.core.backup.BackupService
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.data.ShoppingRepository
import com.recipeapp.core.data.SystemClock
import com.recipeapp.core.data.openAndroidDatabase
import com.recipeapp.core.files.ImageStore
import com.recipeapp.app.consent.ConsentBroker
import com.recipeapp.app.drafts.DraftStore
import com.recipeapp.app.importing.FilePicker
import com.recipeapp.core.importing.AndroidPdfPageRenderer
import com.recipeapp.core.importing.AndroidPdfReader
import com.recipeapp.core.importing.ConsentPolicy
import com.recipeapp.core.importing.ImportService
import com.recipeapp.core.keys.AndroidKeyVault
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import java.io.File

/** Product graph: Keystore-backed key, app-private database and files. Nano provider is wired in P6/P7. */
fun createAndroidGraph(context: Context, filePicker: FilePicker = AndroidFilePicker(context)): AppGraph {
    val app = context.applicationContext
    val images = ImageStore(File(app.filesDir, "files").absolutePath)
    val db = openAndroidDatabase(app)
    val repo = RecipeRepository(db, images)
    val shopping = ShoppingRepository(db)
    val http = HttpClient(CIO)
    val keys = AndroidKeyVault(app)
    val consent = ConsentPolicy(repo, SystemClock)
    val broker = ConsentBroker(consent)
    val renderer = AndroidPdfPageRenderer(app)
    val scaler = AndroidImageScaler()
    val reader = MlKitTextReader()
    val importService = ImportService(
        http, keys, onDevice = null, pdf = AndroidPdfReader(app), cloudConsent = broker::ask,
        reader = reader, scaler = scaler, renderer = renderer,
    )
    // The pickers launch activity results, so they need the hosting Activity, not the application context.
    val gallery = AndroidImagePicker(context)
    val debuggable = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    return AppGraph(repo, shopping, images, importService, keys, consent, SystemClock, http,
        sharer = AndroidSharer(app), consentBroker = broker, filePicker = filePicker, pageRenderer = renderer,
        backup = BackupService(repo, shopping, images), backupFiles = AndroidBackupFiles(app),
        drafts = DraftStore(File(app.filesDir, "drafts").absolutePath),
        documentScanner = AndroidDocumentScanner(context, fallback = gallery), imagePicker = gallery, cropper = AndroidImageCropper(), scaler = scaler,
        debugActions = if (!debuggable) emptyList() else {
            val recorder = OcrFixtureRecorder(context, gallery, scaler, reader)
            listOf(DebugAction("Record OCR fixture") { recorder.record() })
        })
}
