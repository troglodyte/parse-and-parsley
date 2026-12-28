package com.recipeapp.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.recipeapp.app.backup.BackupFiles
import com.recipeapp.app.backup.PickedBackup
import com.recipeapp.app.consent.ConsentBroker
import com.recipeapp.app.drafts.DraftStore
import com.recipeapp.app.importing.FilePicker
import com.recipeapp.app.importing.ImagePicker
import com.recipeapp.app.importing.PickedFile
import com.recipeapp.app.share.Sharer
import com.recipeapp.core.backup.BackupService
import com.recipeapp.core.data.Clock
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.data.ShoppingRepository
import com.recipeapp.core.db.RecipeDatabase
import com.recipeapp.core.files.ImageStore
import com.recipeapp.core.markdown.MarkdownBundle
import com.recipeapp.importer.model.Ingredient
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.core.importing.ConsentPolicy
import com.recipeapp.core.importing.ImportService
import com.recipeapp.core.importing.PdfBoxPdfReader
import com.recipeapp.core.keys.EnvKeyVault
import com.recipeapp.core.importing.KeyVault
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import kotlinx.io.Buffer
import kotlinx.io.Sink
import kotlinx.io.files.Path
import java.nio.file.Files

class FakeSharer : Sharer {
    val texts = mutableListOf<Pair<String, String>>()
    val bundles = mutableListOf<MarkdownBundle>()
    /** A share sheet is its own feedback: [silent] answers with no message, as Android does. */
    var silent = false
    override fun shareText(title: String, text: String): String? { texts += title to text; return "text".takeUnless { silent } }
    override fun shareBundle(bundle: MarkdownBundle): String? { bundles += bundle; return "bundle".takeUnless { silent } }
}

class FakePicker(var next: PickedFile? = null) : FilePicker {
    override suspend fun pick() = next
}

/** A picked backup that counts how often it is closed. */
class FakeBackup(override val path: Path = Path("backup.zip")) : PickedBackup {
    var closed = 0
    override fun close() { closed++ }
}

/** Saves into [saved]; [cancelSave] and a null [next] act like the user closing the dialog. */
class FakeBackupFiles(var next: FakeBackup? = null) : BackupFiles {
    var cancelSave = false
    var suggested: String? = null
    var picks = 0
    val saved = Buffer()
    override suspend fun save(suggestedName: String, write: (Sink) -> Unit): Boolean {
        suggested = suggestedName
        if (cancelSave) return false
        write(saved)
        return true
    }
    override suspend fun pick(): PickedBackup? { picks++; return next }
}

class TestClock(var now: Long = 1_700_000_000_000) : Clock {
    override fun nowMillis(): Long = now
}

/** In-memory database plus a temp image folder. */
class TestEnv {
    val clock = TestClock()
    val images = ImageStore(Files.createTempDirectory("app-test").toFile().absolutePath)
    /** Shared by every [graph], as a restarted app shares its files. */
    val draftFolder = Files.createTempDirectory("app-drafts").toFile()
    private val db =
        RecipeDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { RecipeDatabase.Schema.create(it) })
    val repo = RecipeRepository(db, images, clock)
    val shopping = ShoppingRepository(db, clock)
    val sharer = FakeSharer()
    val picker = FakePicker()
    val backupFiles = FakeBackupFiles()

    /** A graph over this environment; the import side is unused by Library and Detail, so it is a stub. */
    fun graph(keys: KeyVault = EnvKeyVault(), imagePicker: ImagePicker? = null): AppGraph {
        val http = HttpClient(CIO)
        val consent = ConsentPolicy(repo, clock)
        val broker = ConsentBroker(consent)
        return AppGraph(
            repo, shopping, images, ImportService(http, keys, onDevice = null, pdf = PdfBoxPdfReader(), cloudConsent = broker::ask),
            keys, consent, clock, http, sharer, broker, picker,
            BackupService(repo, shopping, images, clock), backupFiles,
            DraftStore(draftFolder.absolutePath),
            cropper = com.recipeapp.core.importing.JavaImageCropper(),
            imagePicker = imagePicker, scaler = com.recipeapp.core.importing.JavaImageScaler(),
        )
    }

    fun save(title: String, vararg ingredients: String, kind: SourceKind = SourceKind.WEB, totalTime: String? = null) = repo.saveNew(
        RecipeDraft(
            title = title, yield = null, totalTime = totalTime, description = null, notes = emptyList(), sourceUrl = null, heroImage = null,
            ingredientGroups = listOf(IngredientGroup(null, ingredients.map { Ingredient(it, null, null, it, null) })),
            steps = listOf("Mix.", "Bake."),
            provenance = Provenance.TEXT_RULES,
        ),
        kind,
    )
}
