package com.recipeapp.app

import com.recipeapp.app.backup.BackupFiles
import com.recipeapp.core.backup.BackupService
import com.recipeapp.core.data.SystemClock
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.data.ShoppingRepository
import com.recipeapp.core.data.openJvmDatabase
import com.recipeapp.core.files.ImageStore
import com.recipeapp.core.importing.ConsentPolicy
import com.recipeapp.core.importing.ImportService
import com.recipeapp.core.importing.PdfBoxPdfReader
import com.recipeapp.core.keys.EnvKeyVault
import com.recipeapp.app.consent.ConsentBroker
import com.recipeapp.app.drafts.DraftStore
import com.recipeapp.app.importing.FilePicker
import com.recipeapp.app.share.Sharer
import com.recipeapp.core.importing.PdfBoxPageRenderer
import com.recipeapp.core.importing.JavaImageCropper
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import java.io.File

/** `corpus/expected` under the repo root given by `-Drecipe.repoRoot` (set by the gradle `run` task), else under the CWD. */
fun defaultCorpusExpected(): File = File(System.getProperty("recipe.repoRoot") ?: ".", "corpus/expected")

/** Dev harness graph: database and files under [dataDir], key from `GEMINI_API_KEY` (never printed). */
fun createDesktopGraph(
    dataDir: File = File(System.getProperty("user.home"), ".local/share/recipe-app-dev"),
    corpusExpected: File = defaultCorpusExpected(),
    sharer: Sharer = DesktopSharer(),
    filePicker: FilePicker = DesktopFilePicker(),
    backupFiles: BackupFiles = DesktopBackupFiles(),
): AppGraph {
    dataDir.mkdirs()
    val images = ImageStore(File(dataDir, "files").absolutePath)
    val db = openJvmDatabase(File(dataDir, "recipes.db").absolutePath)
    val repo = RecipeRepository(db, images)
    val shopping = ShoppingRepository(db)
    val http = HttpClient(CIO)
    val keys = EnvKeyVault()
    val consent = ConsentPolicy(repo, SystemClock)
    val broker = ConsentBroker(consent)
    val importService = ImportService(http, keys, onDevice = null, pdf = PdfBoxPdfReader(), cloudConsent = broker::ask)
    val loader = CorpusSampleLoader(repo, corpusExpected)
    return AppGraph(
        repository = repo, shopping = shopping, images = images, importService = importService, keyVault = keys, consent = consent,
        clock = SystemClock, http = http, sharer = sharer, consentBroker = broker, filePicker = filePicker,
        backup = BackupService(repo, shopping, images), backupFiles = backupFiles,
        drafts = DraftStore(File(dataDir, "drafts").absolutePath),
        pageRenderer = PdfBoxPageRenderer(),
        cropper = JavaImageCropper(),
        debugActions = listOf(
            DebugAction("Load corpus samples") {
                if (!corpusExpected.isDirectory) "No ${corpusExpected.absolutePath}; set -Drecipe.repoRoot or run from the repo root."
                else loader.load().let { "Added ${it.added}, skipped ${it.skipped} already present." }
            },
        ),
    )
}
