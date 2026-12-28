package com.recipeapp.core

import com.recipeapp.core.data.NewRecipeExtras
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.markdown.CookedEntry
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.core.model.Ingredient
import com.recipeapp.importer.model.SourceKind
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class RecipeRepositoryTest {
    private val env = Env()
    private val repo = env.repo

    @Test
    fun `saving a draft and reading it back keeps every field`() {
        val saved = repo.saveNew(draft(), SourceKind.WEB)
        val read = assertNotNull(repo.get(saved.id))
        assertEquals(saved, read)
        assertEquals("Pancakes", read.title)
        assertEquals("4 servings", read.yield)
        assertEquals("30 min", read.totalTime)
        assertNull(read.prepTime)
        assertNull(read.cookTime)
        assertEquals("Rest the batter.\n\nDouble for a crowd.", read.notes)
        assertEquals(listOf("Mix.", "Fry."), read.steps)
        assertEquals(listOf(null, "Topping"), read.ingredientGroups.map { it.name })
        assertEquals(
            Ingredient("2 cups flour", 2.0, 3.0, "cups", "2 cups flour", null),
            read.ingredientGroups[0].ingredients[0],
        )
        assertEquals("warmed", read.ingredientGroups[1].ingredients[0].preparation)
        assertEquals(SourceKind.WEB, read.sourceKind)
        assertEquals(1_000, read.createdAt)
    }

    @Test
    fun `setHeroImage keeps the image it replaces as the first photo in the notes`() {
        val saved = repo.saveNew(draft(), SourceKind.IMAGE)
        val png = assertNotNull(repo.setHeroImage(saved.id, byteArrayOf(1), "image/png"))
        val jpg = assertNotNull(repo.setHeroImage(saved.id, byteArrayOf(2), "image/jpeg"))
        assertTrue(png != jpg)
        assertContentEquals(byteArrayOf(1), env.images.read(png))
        assertContentEquals(byteArrayOf(2), env.images.read(jpg))
        assertEquals(listOf(png), repo.get(saved.id)!!.photos)
        assertEquals(listOf(jpg, png), repo.get(saved.id)!!.pictures)
        assertEquals(jpg, repo.get(saved.id)!!.heroImage)
    }

    @Test
    fun `setHeroImage stores the bytes and points the recipe at them`() {
        val saved = repo.saveNew(draft(), SourceKind.IMAGE)
        assertNull(saved.heroImage)
        env.clock.advance()
        val path = assertNotNull(repo.setHeroImage(saved.id, byteArrayOf(9, 8, 7)))
        val read = assertNotNull(repo.get(saved.id))
        assertEquals(path, read.heroImage)
        assertContentEquals(byteArrayOf(9, 8, 7), env.images.read(path))
        assertEquals(saved.steps, read.steps)
        assertTrue(read.updatedAt > saved.updatedAt)
        assertNull(repo.setHeroImage("missing", byteArrayOf(1)))
    }

    @Test
    fun `photos are added in order and survive an edit of the recipe`() {
        val saved = repo.saveNew(draft(), SourceKind.WEB)
        env.clock.advance()
        repo.addPhotos(saved.id, listOf(byteArrayOf(1), byteArrayOf(2)))
        repo.addPhotos(saved.id, listOf(byteArrayOf(3)))
        val read = repo.get(saved.id)!!
        assertEquals(listOf<Byte>(1, 2, 3), read.photos.map { env.images.read(it)!!.single() })
        assertTrue(read.updatedAt > saved.updatedAt)
        assertEquals(read.photos, repo.saveEdits(read.copy(title = "Crepes")).photos)
        repo.addPhotos("missing", listOf(byteArrayOf(1)))
    }

    @Test
    fun `making a photo the hero image swaps the two`() {
        val id = repo.saveNew(draft(heroBytes = byteArrayOf(9)), SourceKind.WEB).id
        repo.addPhotos(id, listOf(byteArrayOf(1), byteArrayOf(2), byteArrayOf(3)))
        val before = repo.get(id)!!
        repo.makeHeroImage(id, before.photos[1])
        val after = repo.get(id)!!
        assertEquals(before.photos[1], after.heroImage)
        assertEquals(listOf(before.photos[0], before.heroImage, before.photos[2]), after.photos)
        assertTrue(after.pictures.all(env.images::exists))
    }

    @Test
    fun `without a hero image the first photo is on the library card until it becomes the hero image`() = runBlocking {
        val id = repo.saveNew(draft(), SourceKind.WEB).id
        repo.addPhotos(id, listOf(byteArrayOf(1)))
        val photo = repo.get(id)!!.photos.single()
        assertEquals(photo, repo.observeLibrary().first().single().heroImage)
        repo.makeHeroImage(id, photo)
        assertEquals(photo, repo.get(id)!!.heroImage)
        assertTrue(repo.get(id)!!.photos.isEmpty())
    }

    @Test
    fun `removing a photo deletes its file and leaves the rest`() {
        val id = repo.saveNew(draft(heroBytes = byteArrayOf(9)), SourceKind.WEB).id
        repo.addPhotos(id, listOf(byteArrayOf(1), byteArrayOf(2)))
        val before = repo.get(id)!!
        repo.removePhoto(id, before.photos[0])
        repo.removePhoto(id, before.heroImage!!) // not a photo in the notes
        assertEquals(before.copy(photos = before.photos.drop(1)), repo.get(id)!!.copy(updatedAt = before.updatedAt))
        assertFalse(env.images.exists(before.photos[0]))
        assertTrue(env.images.exists(before.heroImage!!))
    }

    @Test
    fun `hero image bytes are stored in the image store`() {
        val saved = repo.saveNew(draft(heroBytes = byteArrayOf(1, 2, 3)), SourceKind.WEB)
        val path = assertNotNull(saved.heroImage)
        assertContentEquals(byteArrayOf(1, 2, 3), env.images.read(path))
    }

    @Test
    fun `an import snapshot is kept with its files`() {
        val saved = repo.saveNew(
            draft(), SourceKind.PDF,
            ImportSnapshot(SourceKind.PDF, null, "page text", mapOf("snapshot/page-1.png" to byteArrayOf(9))),
        )
        val record = assertNotNull(repo.getImportRecord(saved.id))
        assertEquals("page text", record.snapshotText)
        assertEquals(SourceKind.PDF, record.kind)
        assertContentEquals(byteArrayOf(9), env.images.read(record.snapshotFiles.single()))
    }

    @Test
    fun `update replaces content but keeps cooked history and creation time`() {
        val saved = repo.saveNew(draft(), SourceKind.WEB)
        repo.addCooked(saved.id, 5_000, "good")
        env.clock.advance()
        val edited = repo.get(saved.id)!!.copy(title = "Better pancakes", steps = listOf("Just fry."))
        repo.update(edited)
        val read = repo.get(saved.id)!!
        assertEquals("Better pancakes", read.title)
        assertEquals(listOf("Just fry."), read.steps)
        assertEquals(1, read.cooked.size)
        assertEquals(1_000, read.createdAt)
    }

    @Test
    fun `cooked history is kept and removing one event leaves the others`() {
        val id = repo.saveNew(draft(), SourceKind.WEB).id
        val a = repo.addCooked(id, 100, "first")
        repo.addCooked(id, 200, null)
        repo.setArchived(id, true)
        repo.setRating(id, 4)
        assertEquals(listOf(100L, 200L), repo.get(id)!!.cooked.map { it.cookedAt })
        repo.removeCooked(a.id)
        assertEquals(listOf(200L), repo.get(id)!!.cooked.map { it.cookedAt })
    }

    @Test
    fun `every write bumps updatedAt`() {
        val id = repo.saveNew(draft(), SourceKind.WEB).id
        var last = repo.get(id)!!.updatedAt
        fun assertBumped(write: () -> Unit) {
            env.clock.advance()
            write()
            val now = repo.get(id)!!.updatedAt
            assertTrue(now > last, "updatedAt should have grown past $last but was $now")
            last = now
        }
        assertBumped { repo.setRating(id, 3) }
        assertBumped { repo.setArchived(id, true) }
        assertBumped { repo.setTags(id, listOf("dinner")) }
        assertBumped { repo.update(repo.get(id)!!.copy(notes = "x")) }
        var eventId = ""
        assertBumped { eventId = repo.addCooked(id, 1, null).id }
        assertBumped { repo.removeCooked(eventId) }
    }

    @Test
    fun `tags are case insensitive and replaced as a set`() {
        val id = repo.saveNew(draft(), SourceKind.WEB).id
        repo.setTags(id, listOf("Dinner", "quick", "dinner"))
        assertEquals(listOf("Dinner", "quick"), repo.get(id)!!.tags)
        repo.setTags(id, listOf("quick"))
        assertEquals(listOf("quick"), repo.get(id)!!.tags)
    }

    @Test
    fun `delete removes every row and the image files`() {
        val id = repo.saveNew(
            draft(heroBytes = byteArrayOf(1)), SourceKind.PDF,
            ImportSnapshot(SourceKind.PDF, null, "t", mapOf("snapshot/p.png" to byteArrayOf(2))),
        ).id
        repo.addCooked(id, 1, null)
        repo.setTags(id, listOf("x"))
        repo.addPhotos(id, listOf(byteArrayOf(3)))
        val hero = repo.get(id)!!.heroImage!!
        val snap = repo.getImportRecord(id)!!.snapshotFiles.single()

        repo.delete(id)

        assertNull(repo.get(id))
        assertNull(repo.getImportRecord(id))
        assertFalse(env.images.exists(hero))
        assertFalse(env.images.exists(snap))
        assertFalse(java.io.File(env.dir, id).exists())
        val db = env.db
        assertTrue(db.contentQueries.groupsFor(id).executeAsList().isEmpty())
        assertTrue(db.contentQueries.ingredientsFor(id).executeAsList().isEmpty())
        assertTrue(db.contentQueries.stepsFor(id).executeAsList().isEmpty())
        assertTrue(db.historyQueries.cookedFor(id).executeAsList().isEmpty())
        assertTrue(db.taggingQueries.tagNamesFor(id).executeAsList().isEmpty())
        assertTrue(db.photoQueries.photosFor(id).executeAsList().isEmpty())
    }

    @Test
    fun `settings round trip`() {
        assertNull(repo.getSetting("k"))
        repo.putSetting("k", "v")
        assertEquals("v", repo.getSetting("k"))
        repo.removeSetting("k")
        assertNull(repo.getSetting("k"))
    }

    @Test
    fun `tags in use leave out the ones no recipe has any more`() {
        val a = repo.saveNew(draft(), SourceKind.WEB, extras = NewRecipeExtras(tags = listOf("soup", "Bread")))
        val b = repo.saveNew(draft(), SourceKind.WEB, extras = NewRecipeExtras(tags = listOf("Soup", "quick"), archived = true))
        assertEquals(listOf("Bread", "quick", "soup"), repo.tagsInUse())
        repo.setTags(a.id, listOf("soup"))
        repo.delete(b.id)
        assertEquals(listOf("soup"), repo.tagsInUse())
    }

    @Test
    fun `a full save stores tags rating times and cooked dates in one go`() {
        val saved = repo.saveNew(
            draft(), SourceKind.TEXT, null,
            NewRecipeExtras(
                attribution = "Gran", prepTime = "10 min", cookTime = "20 min", rating = 4,
                tags = listOf("Dinner", "dinner", "quick"), archived = true,
                cooked = listOf(CookedEntry(500, "nice"), CookedEntry(900, null)),
            ),
        )
        val read = assertNotNull(repo.get(saved.id))
        assertEquals(saved, read)
        assertEquals("Gran", read.attribution)
        assertEquals("10 min", read.prepTime)
        assertEquals("20 min", read.cookTime)
        assertEquals(4, read.rating)
        assertTrue(read.archived)
        assertEquals(listOf("Dinner", "quick"), read.tags)
        assertEquals(listOf(500L, 900L), read.cooked.map { it.cookedAt })
    }

    @Test
    fun `a full save that fails part way leaves nothing behind`() {
        var calls = 0
        val failing = RecipeRepository(env.db, env.images, env.clock, object : com.recipeapp.core.data.IdGenerator {
            override fun newId(): String { if (++calls > 9) error("boom"); return "x-$calls" }
        })
        val extras = NewRecipeExtras(tags = listOf("a"), cooked = listOf(CookedEntry(1, null)))
        assertFailsWith<IllegalStateException> { failing.saveNew(draft(), SourceKind.TEXT, null, extras) }
        assertNull(repo.get("x-1"))
        assertTrue(env.db.recipeQueries.librarySummaries { id, _, _, _, _, _, _, _, _, _, _, _, _ -> id }.executeAsList().isEmpty())
        assertTrue(env.db.taggingQueries.tagByName("a").executeAsList().isEmpty())
    }

    @Test
    fun `saving edits writes fields and tags together`() {
        val id = repo.saveNew(draft(), SourceKind.WEB).id
        repo.setTags(id, listOf("old"))
        val saved = repo.saveEdits(repo.get(id)!!.copy(title = "New", rating = 5, tags = listOf("fresh", "Fresh")))
        assertEquals("New", saved.title)
        assertEquals(5, saved.rating)
        assertEquals(listOf("fresh"), saved.tags)
    }
}
