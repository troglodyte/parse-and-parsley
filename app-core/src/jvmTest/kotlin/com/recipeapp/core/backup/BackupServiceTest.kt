package com.recipeapp.core.backup

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.recipeapp.core.FakeClock
import com.recipeapp.core.data.IdGenerator
import com.recipeapp.core.data.NewRecipeExtras
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.data.ShoppingRepository
import com.recipeapp.core.data.UuidGenerator
import com.recipeapp.core.db.RecipeDatabase
import com.recipeapp.core.draft
import com.recipeapp.core.files.ImageStore
import com.recipeapp.core.markdown.CookedEntry
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.core.model.Recipe
import com.recipeapp.importer.model.SourceKind
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.io.asSink
import kotlinx.io.buffered
import kotlinx.io.files.Path

private class Device(now: Long = 1_000) {
    val clock = FakeClock(now)
    val dir: File = Files.createTempDirectory("backup-images").toFile()
    val images = ImageStore(dir.absolutePath)
    val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { RecipeDatabase.Schema.create(it) }
    val db = RecipeDatabase(driver)

    /** Set to make the next id requests fail, to break a restore half way. */
    var idsLeft = Int.MAX_VALUE
    var idFailure: () -> Throwable = { IllegalStateException("injected") }
    private val ids = IdGenerator { if (idsLeft-- <= 0) throw idFailure() else UuidGenerator.newId() }
    val repo = RecipeRepository(db, images, clock, ids)
    val shopping = ShoppingRepository(db, clock)
    val backup = BackupService(repo, shopping, images, clock)

    fun zip(): File = File.createTempFile("backup", ".zip").also { file ->
        file.outputStream().asSink().buffered().use { backup.write(it) }
    }

    fun plan(file: File) = backup.plan(Path(file.path))

    fun restore(file: File) = backup.restore(Path(file.path), plan(file))

    fun recipe(title: String = "Pancakes", hero: ByteArray? = byteArrayOf(1, 2, 3)): Recipe = repo.saveNew(
        draft(title = title, heroBytes = hero), SourceKind.PDF,
        ImportSnapshot(
            SourceKind.PDF, "https://example.com/a.pdf", "page text",
            mapOf("original.pdf" to byteArrayOf(4, 5), "snapshot/page-1.png" to byteArrayOf(6)),
        ),
        NewRecipeExtras(
            attribution = "Gran", prepTime = "5 min", cookTime = "10 min", rating = 4, tags = listOf("Breakfast", "easy"),
            archived = true, cooked = listOf(CookedEntry(500, "good"), CookedEntry(700, null)),
        ),
    )

    fun files(): Map<String, List<Byte>> =
        dir.walk().filter { it != dir }.associate {
            it.relativeTo(dir).invariantSeparatorsPath to if (it.isFile) it.readBytes().toList() else emptyList()
        }

    fun rows(): List<String> = listOf(
        "Recipe", "IngredientGroup", "Ingredient", "Step", "Tag", "RecipeTag", "CookedEvent", "ImportRecord",
        "ShoppingItem", "CategoryOverride", "Setting", "RecipePhoto",
    ).flatMap { table ->
        driver.executeQuery(null, "SELECT * FROM $table", { cursor ->
            val out = mutableListOf<String>()
            while (cursor.next().value) {
                // getString past the last column throws, which ends the row
                val row = generateSequence(0) { it + 1 }
                    .map { i -> runCatching { cursor.getString(i).toString() } }
                    .takeWhile { it.isSuccess }.joinToString("|") { it.getOrThrow() }
                out += "$table:$row"
            }
            QueryResult.Value(out.sorted())
        }, 0).value
    }

    fun state() = rows() to files()
}

private fun entries(file: File): LinkedHashMap<String, ByteArray> = ZipFile(file).use { zip ->
    LinkedHashMap<String, ByteArray>().apply {
        zip.entries().asSequence().forEach { put(it.name, zip.getInputStream(it).readBytes()) }
    }
}

private fun zipOf(entries: Map<String, ByteArray>): File = File.createTempFile("crafted", ".zip").also { file ->
    ZipOutputStream(file.outputStream()).use { zip ->
        entries.forEach { (name, bytes) ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(bytes)
            zip.closeEntry()
        }
    }
}

private fun File.edited(change: LinkedHashMap<String, ByteArray>.() -> Unit): File = zipOf(entries(this).apply(change))

private fun LinkedHashMap<String, ByteArray>.rewrite(name: String, from: String, to: String) {
    val text = getValue(name).decodeToString()
    assertTrue(from in text, "$from not in $text")
    put(name, text.replace(from, to).encodeToByteArray())
}

class BackupServiceTest {
    private fun source() = Device().apply { recipe() }

    @Test
    fun `a full recipe comes back equal in an empty library`() {
        val from = source()
        val id = from.repo.getAll().single()
        val to = Device(9_000)
        val file = from.zip()
        val plan = to.plan(file)
        assertEquals(listOf(id), plan.add)
        assertEquals(emptyList(), plan.replace)
        assertEquals(1_000, plan.createdAt)
        assertEquals(RestoreResult(1, 0, 0), to.backup.restore(Path(file.path), plan))
        assertEquals(from.repo.get(id), to.repo.get(id))
        assertEquals(from.repo.getImportRecord(id), to.repo.getImportRecord(id))
        assertEquals(from.files(), to.files())
    }

    @Test
    fun `photos in the notes come back in order, also over a recipe that has its own`() {
        val from = source()
        val id = from.repo.getAll().single()
        val to = Device()
        from.repo.addPhotos(id, listOf(byteArrayOf(7), byteArrayOf(8)))
        to.restore(from.zip())
        assertEquals(from.repo.get(id), to.repo.get(id))

        from.clock.now = 2_000
        from.repo.makeHeroImage(id, from.repo.get(id)!!.photos[1])
        assertEquals(RestoreResult(0, 1, 0), to.restore(from.zip()))
        val restored = to.repo.get(id)!!
        assertEquals(listOf(listOf<Byte>(8), listOf<Byte>(7), listOf<Byte>(1, 2, 3)), restored.pictures.map { to.images.read(it)!!.toList() })
        assertEquals(3, to.files().keys.count { it.endsWith(".jpg") || it.endsWith("hero.png") }, "no orphans: ${to.files().keys}")
    }

    @Test
    fun `write reports what it put in and what was missing`() {
        val from = source()
        val id = from.repo.getAll().single()
        File(from.dir, "$id/hero.png").delete()
        val out = File.createTempFile("backup", ".zip")
        val summary = out.outputStream().asSink().buffered().use { from.backup.write(it) }
        assertEquals(BackupSummary(recipes = 1, files = 2, missingFiles = 1), summary)
        val to = Device()
        assertEquals(RestoreResult(1, 0, 1), to.restore(out))
        assertEquals("$id/hero.png", to.repo.get(id)!!.heroImage)
    }

    @Test
    fun `a newer copy in the backup replaces the local one and its files`() {
        val from = source()
        val id = from.repo.getAll().single()
        val to = Device()
        to.restore(from.zip())
        from.clock.now = 2_000
        from.repo.setHeroImage(id, byteArrayOf(9, 9), "image/png")
        from.repo.update(from.repo.get(id)!!.copy(title = "Crêpes", tags = emptyList()))
        from.repo.setTags(id, listOf("French"))
        from.repo.removeCooked(from.repo.get(id)!!.cooked.first().id)
        to.clock.now = 5_000
        val file = from.zip()
        assertEquals(listOf(id), to.plan(file).replace)
        assertEquals(RestoreResult(0, 1, 0), to.restore(file))
        val restored = to.repo.get(id)!!
        val sent = from.repo.get(id)!!
        fun moved(path: String) = "$id/restored-5000/" + path.removePrefix("$id/")
        assertEquals(sent.copy(heroImage = moved(sent.heroImage!!), photos = listOf(moved("$id/hero.png"))), restored)
        assertContentEquals(byteArrayOf(9, 9), to.images.read(restored.heroImage!!))
        val record = to.repo.getImportRecord(id)!!
        assertEquals(
            listOf("$id/restored-5000/original.pdf", "$id/restored-5000/snapshot/page-1.png"), record.snapshotFiles,
        )
        assertEquals(
            (record.snapshotFiles + restored.pictures).toSet(),
            to.files().keys.filter { File(to.dir, it).isFile }.toSet(),
        )
    }

    @Test
    fun `an image the backup lost is kept where it still exists`() {
        val from = source()
        val id = from.repo.getAll().single()
        val to = Device()
        to.restore(from.zip())
        File(from.dir, "$id/hero.png").delete()
        from.clock.now = 2_000
        from.repo.setRating(id, 1)
        assertEquals(RestoreResult(0, 1, 0), to.restore(from.zip()))
        assertContentEquals(byteArrayOf(1, 2, 3), to.images.read(to.repo.get(id)!!.heroImage!!))
    }

    @Test
    fun `restoring again never reuses a folder that is in use`() {
        val from = source()
        val id = from.repo.getAll().single()
        val to = Device()
        to.restore(from.zip())
        to.clock.now = 5_000
        for (now in listOf(2_000L, 3_000L)) {
            from.clock.now = now
            from.repo.setRating(id, 1)
            to.restore(from.zip())
        }
        val hero = to.repo.get(id)!!.heroImage!!
        assertEquals("$id/restored-5000-2/hero.png", hero)
        assertContentEquals(byteArrayOf(1, 2, 3), to.images.read(hero))
    }

    @Test
    fun `a restored library backs up and restores without nesting folders`() {
        val first = source()
        val id = first.repo.getAll().single()
        val second = Device()
        second.restore(first.zip())
        first.clock.now = 2_000
        first.repo.setRating(id, 1)
        second.clock.now = 3_000
        second.restore(first.zip())
        assertEquals("$id/restored-3000/hero.png", second.repo.get(id)!!.heroImage)

        val third = Device()
        third.restore(second.zip())
        assertEquals(second.repo.get(id), third.repo.get(id))
        assertEquals(second.files(), third.files())

        second.clock.now = 4_000
        second.repo.setRating(id, 2)
        third.clock.now = 6_000
        third.restore(second.zip())
        assertEquals("$id/restored-6000/hero.png", third.repo.get(id)!!.heroImage)
    }

    @Test
    fun `replacing the hero of a restored recipe moves it to the notes`() {
        val first = source()
        val id = first.repo.getAll().single()
        val to = Device()
        to.restore(first.zip())
        first.clock.now = 2_000
        first.repo.setRating(id, 1)
        to.clock.now = 3_000
        to.restore(first.zip())
        to.repo.setHeroImage(id, byteArrayOf(8), "image/jpeg")
        val old = "$id/restored-3000/hero.png"
        assertEquals(listOf(old), to.repo.get(id)!!.photos)
        assertTrue(to.images.exists(old))
    }

    @Test
    fun `a newer or equally new local copy is kept`() {
        val from = source()
        val id = from.repo.getAll().single()
        val to = Device()
        val file = from.zip()
        to.restore(file)
        val equal = to.plan(file)
        assertEquals(emptyList(), equal.add + equal.replace)
        assertEquals(1, equal.unchanged)
        to.clock.now = 2_000
        to.repo.setRating(id, 2)
        val before = to.state()
        assertEquals(1, to.plan(file).unchanged)
        assertEquals(RestoreResult(0, 0, 0), to.restore(file))
        assertEquals(before, to.state())
    }

    @Test
    fun `plan changes nothing`() {
        val from = source()
        from.shopping.addManual("milk")
        val to = Device()
        val before = to.state()
        val plan = to.plan(from.zip())
        assertEquals(1, plan.add.size)
        assertEquals(1, plan.shoppingLines)
        assertEquals(before, to.state())
    }

    @Test
    fun `a recipe changed between plan and restore is not overwritten`() {
        val from = source()
        val id = from.repo.getAll().single()
        val to = Device()
        to.restore(from.zip())
        from.clock.now = 2_000
        from.repo.setRating(id, 1)
        val file = from.zip()
        val plan = to.plan(file)
        assertEquals(listOf(id), plan.replace)
        to.clock.now = 2_000
        to.repo.setRating(id, 5)
        val before = to.state()
        assertEquals(RestoreResult(0, 0, 0), to.backup.restore(Path(file.path), plan))
        assertEquals(before, to.state())
    }

    /** The recheck inside the transaction, for a change made after files were already extracted. */
    @Test
    fun `a recipe changed while files are being extracted is not overwritten`() {
        val from = source()
        val id = from.repo.getAll().single()
        val to = Device()
        to.restore(from.zip())
        from.clock.now = 2_000
        from.repo.setRating(id, 1)
        val file = from.zip()
        val plan = to.plan(file)
        var changed = false
        var before: Pair<List<String>, Map<String, List<Byte>>>? = null
        // The clock is read once while extracting, to name the new folder.
        val racing = BackupService(to.repo, to.shopping, to.images) {
            if (!changed) {
                changed = true
                to.clock.now = 7_000
                to.repo.setRating(id, 5)
                before = to.state()
            }
            to.clock.now
        }
        assertEquals(RestoreResult(0, 0, 0), racing.restore(Path(file.path), plan))
        assertEquals(before, to.state())
    }

    @Test
    fun `recipes outside the plan are not touched`() {
        val from = source()
        val first = from.repo.getAll().single()
        from.recipe("Waffles")
        val to = Device()
        val file = from.zip()
        val plan = to.plan(file).copy(add = listOf(first))
        assertEquals(RestoreResult(1, 0, 0), to.backup.restore(Path(file.path), plan))
        assertEquals(listOf(first), to.repo.getAll())
        assertEquals(setOf(first), to.dir.list()!!.toSet())
    }

    @Test
    fun `existing tags are reused ignoring case`() {
        val from = source()
        val to = Device()
        val own = to.repo.saveNew(draft(), SourceKind.WEB, extras = NewRecipeExtras(tags = listOf("BREAKFAST")))
        to.restore(from.zip())
        assertEquals(2, to.rows().count { it.startsWith("Tag:") })
        assertNotNull(to.repo.get(own.id))
    }

    @Test
    fun `shopping lines come back only to an empty device`() {
        val from = source()
        from.shopping.addRecipe(from.repo.get(from.repo.getAll().single())!!)
        from.shopping.addManual("milk")
        val lines = lines(from)
        from.shopping.setChecked(listOf(lines.last().id), true)
        val file = from.zip()

        val empty = Device()
        assertEquals(4, empty.plan(file).shoppingLines)
        assertEquals(4, empty.restore(file).shoppingLines)
        assertEquals(from.rows().filter { it.startsWith("Shopping") }, empty.rows().filter { it.startsWith("Shopping") })

        val withRecipe = Device().apply { repo.saveNew(draft(), SourceKind.WEB) }
        assertEquals(0, withRecipe.plan(file).shoppingLines)
        withRecipe.restore(file)
        assertEquals(emptyList(), lines(withRecipe))

        val withLine = Device().apply { shopping.addManual("eggs") }
        assertEquals(0, withLine.plan(file).shoppingLines)
        withLine.restore(file)
        assertEquals(listOf("eggs"), lines(withLine).map { it.raw })

        val filledSincePlan = Device()
        val plan = filledSincePlan.plan(file)
        filledSincePlan.shopping.addManual("eggs")
        assertEquals(0, filledSincePlan.backup.restore(Path(file.path), plan).shoppingLines)
        assertEquals(listOf("eggs"), lines(filledSincePlan).map { it.raw })
    }

    @Test
    fun `category corrections merge by ingredient with the newer one winning`() {
        val from = Device(2_000)
        from.shopping.setCategory("milk", "FROZEN")
        from.shopping.setCategory("flour", "OTHER")
        from.shopping.setCategory("egg", "OTHER")
        from.shopping.setCategory("rice", "OTHER")
        val to = Device(1_000)
        to.shopping.setCategory("milk", "DAIRY")
        to.clock.now = 3_000
        to.shopping.setCategory("flour", "BAKING")
        to.clock.now = 2_000
        to.shopping.setCategory("egg", "DAIRY")
        val file = from.zip()
        assertEquals(2, to.plan(file).corrections)
        assertEquals(RestoreResult(0, 0, 0, corrections = 2), to.restore(file))
        assertTrue(to.plan(file).isEmpty)
        val result = runBlocking { to.shopping.observeCategories().first() }
        assertEquals(mapOf("milk" to "FROZEN", "flour" to "BAKING", "egg" to "DAIRY", "rice" to "OTHER"), result)
    }

    @Test
    fun `settings are not in the backup`() {
        val from = source()
        from.repo.putSetting("cloudConsent", "consent-marker")
        val all = entries(from.zip())
        assertTrue(all.values.none { "consent-marker" in it.decodeToString() || "cloudConsent" in it.decodeToString() })
    }

    // ---- refusals ----

    private fun refused(file: File, to: Device = Device(), message: String? = null) {
        val before = to.state()
        val error = assertFailsWith<BackupException> { to.restore(file) }
        if (message != null) assertTrue(message in error.message!!, error.message)
        assertEquals(before, to.state())
    }

    /** Restore alone must refuse too: the file can change after [BackupService.plan]. */
    private fun refusedByBoth(file: File, message: String? = null, to: Device = Device()) {
        refused(file, to, message)
        assertFailsWith<BackupException> { to.plan(file) }
        val before = to.state()
        val plan = RestorePlan(0, listOf(goodId), emptyList(), 0, 0)
        assertFailsWith<BackupException> { to.backup.restore(Path(file.path), plan) }
        assertEquals(before, to.state())
    }

    private val good by lazy { source().zip() }
    private val goodId by lazy { entries(good).keys.single { it.startsWith("recipes/") }.removePrefix("recipes/").removeSuffix(".json") }
    private val json by lazy { "recipes/$goodId.json" }

    @Test
    fun `things that are not a backup are refused`() {
        refusedByBoth(File.createTempFile("junk", ".zip").apply { writeText("hello") })
        refusedByBoth(File.createTempFile("junk", ".zip").apply { writeBytes(good.readBytes().copyOf(good.length().toInt() / 2)) })
        refusedByBoth(zipOf(mapOf("a.txt" to byteArrayOf(1))), "isn't a")
        refusedByBoth(good.edited { rewrite("manifest.json", "parse-and-parsley-backup", "something-else") }, "isn't a")
        refusedByBoth(File("/no/such/file.zip"))
    }

    @Test
    fun `a backup from a newer version is refused`() {
        refusedByBoth(good.edited { rewrite("manifest.json", "\"version\":1", "\"version\":2") }, "newer version")
    }

    @Test
    fun `damaged contents are refused`() {
        refusedByBoth(good.edited { rewrite(json, "\"id\":\"$goodId\"", "\"id\":\"00000000-0000-0000-0000-000000000000\"") })
        refusedByBoth(good.edited { put("recipes/not-a-uuid.json", getValue(json)) })
        refusedByBoth(good.edited { put(json, "{".encodeToByteArray()) })
        refusedByBoth(good.edited { put("shopping.json", "[]".encodeToByteArray()) })
        refusedByBoth(good.edited { remove(json) })
        refusedByBoth(good.edited { rewrite(json, "\"rating\":4", "\"rating\":9") })
        refusedByBoth(good.edited { rewrite(json, "\"sourceKind\":\"PDF\"", "\"sourceKind\":\"FAX\"") })
        refusedByBoth(good.edited { rewrite(json, "\"provenance\":\"TEXT_RULES\"", "\"provenance\":\"GUESS\"") })
    }

    @Test
    fun `paths that leave the recipe's folder are refused`() {
        val other = "00000000-0000-0000-0000-000000000000"
        val bad = listOf(
            "$goodId/../x", "$other/hero.png", "$goodId//x", "$goodId/./x", "$goodId/a\\\\..\\\\x", "$goodId/a\\u0000", "/$goodId/x", goodId, "../x",
            // Stored one path per line, so a line break would smuggle in a second path.
            "$goodId/a\\n../../x", "$goodId/a\\r../x",
        )
        for (path in bad) {
            refusedByBoth(good.edited { rewrite(json, "\"$goodId/hero.png\"", "\"$path\"") })
            refusedByBoth(good.edited { rewrite(json, "\"$goodId/original.pdf\"", "\"$path\"") })
        }
        refusedByBoth(good.edited { put("files/$goodId/../x", byteArrayOf(1)) })
        refusedByBoth(good.edited { put("files/nobody/x", byteArrayOf(1)) })
    }

    @Test
    fun `a file whose bytes are corrupted is refused`() {
        val bytes = ByteArray(200) { 'Q'.code.toByte() }
        val from = Device().apply { recipe(hero = bytes) }
        val id = from.repo.getAll().single()
        val good = from.zip()
        val stored = File.createTempFile("stored", ".zip")
        ZipOutputStream(stored.outputStream()).use { zip ->
            zip.setLevel(0)
            entries(good).forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        val raw = stored.readBytes()
        val at = raw.decodeToString().indexOf("Q".repeat(200))
        assertTrue(at > 0 && id.isNotEmpty())
        raw[at + 10] = 'R'.code.toByte()
        stored.writeBytes(raw)
        refused(stored)
    }

    @Test
    fun `every size limit is enforced on the bytes read`() {
        val tight = listOf(
            BackupLimits(manifestBytes = 10), BackupLimits(jsonBytes = 100), BackupLimits(fileBytes = 2),
            BackupLimits(totalBytes = 900), BackupLimits(entries = 3),
        )
        for (limits in tight) refused(good, Device().apply { backup.limits = limits })
    }

    @Test
    fun `a backup that could not be restored is not written`() {
        for (limits in listOf(BackupLimits(fileBytes = 2), BackupLimits(jsonBytes = 100), BackupLimits(totalBytes = 900))) {
            val from = source()
            from.backup.limits = limits
            assertFailsWith<BackupException> { from.zip() }
        }
    }

    private fun updated(): Pair<Device, File> {
        val from = source()
        from.recipe("Waffles")
        val to = Device()
        to.restore(from.zip())
        from.clock.now = 2_000
        from.repo.getAll().forEach { from.repo.setRating(it, 1) }
        from.recipe("Toast")
        to.clock.now = 5_000
        return to to from.zip()
    }

    @Test
    fun `a failure half way rolls back and removes the extracted files`() {
        for (allowed in listOf(0, 5, 20)) {
            val (to, file) = updated()
            val before = to.state()
            val plan = to.plan(file)
            to.idsLeft = allowed
            assertFailsWith<BackupException> { to.backup.restore(Path(file.path), plan) }
            assertEquals(before, to.state())
        }
    }

    @Test
    fun `a constraint violation is reported and changes nothing`() {
        val from = source()
        from.recipe("Waffles")
        val file = from.zip()
        val names = entries(file).keys.filter { it.startsWith("recipes/") }
        val eventId = from.repo.get(names[0].removePrefix("recipes/").removeSuffix(".json"))!!.cooked[0].id
        val otherId = from.repo.get(names[1].removePrefix("recipes/").removeSuffix(".json"))!!.cooked[0].id
        refused(file.edited { rewrite(names[1], otherId, eventId) })
    }

    @Test
    fun `cancellation is not turned into a backup error`() {
        val (to, file) = updated()
        val before = to.state()
        val plan = to.plan(file)
        to.idsLeft = 3
        to.idFailure = { CancellationException("stop") }
        assertFailsWith<CancellationException> { to.backup.restore(Path(file.path), plan) }
        assertEquals(before, to.state())
    }

    @Test
    fun `a failed restore into an empty library leaves no folders`() {
        val to = Device()
        val file = source().zip()
        val plan = to.plan(file)
        to.idsLeft = 0
        assertFailsWith<BackupException> { to.backup.restore(Path(file.path), plan) }
        assertNull(to.dir.list()!!.firstOrNull())
    }

    private fun lines(device: Device) = runBlocking { device.shopping.observeLines().first() }
}

private fun RecipeRepository.getAll(): List<String> = updateTimes().entries.sortedBy { it.value }.map { it.key }
