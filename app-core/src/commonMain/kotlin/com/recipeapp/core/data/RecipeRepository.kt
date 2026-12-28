package com.recipeapp.core.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.recipeapp.core.db.RecipeDatabase
import com.recipeapp.core.files.ImageHeader
import com.recipeapp.core.files.ImageStore
import com.recipeapp.core.markdown.CookedEntry
import com.recipeapp.core.model.CookedEvent
import com.recipeapp.core.model.ImportRecord
import com.recipeapp.core.model.ImportSnapshot
import com.recipeapp.core.model.Ingredient
import com.recipeapp.core.model.IngredientGroup
import com.recipeapp.core.model.LibraryFilter
import com.recipeapp.core.model.Recipe
import com.recipeapp.core.model.RecipeSummary
import com.recipeapp.core.model.toRecipe
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** What a [RecipeDraft] cannot carry, saved together with a new recipe by [RecipeRepository.saveNew]. */
data class NewRecipeExtras(
    val attribution: String? = null,
    val prepTime: String? = null,
    val cookTime: String? = null,
    val rating: Int = 0,
    val tags: List<String> = emptyList(),
    val archived: Boolean = false,
    val cooked: List<CookedEntry> = emptyList(),
)

/**
 * Stores recipes. Every write to a recipe, or to anything it owns (tags, cooked events, content), sets the
 * recipe's `updatedAt` from [clock]. Ids come from [ids]. Deleting a recipe also deletes its files.
 */
class RecipeRepository(
    private val db: RecipeDatabase,
    private val images: ImageStore,
    private val clock: Clock = SystemClock,
    private val ids: IdGenerator = UuidGenerator,
) {
    private val recipes = db.recipeQueries
    private val content = db.contentQueries
    private val tagging = db.taggingQueries
    private val history = db.historyQueries
    private val settings = db.settingQueries
    private val photos = db.photoQueries

    // ---- create / update ----

    /**
     * Saves a reviewed draft as a new recipe, with its hero image bytes and the import snapshot if given.
     * Everything a draft cannot carry ([extras]: tags, rating, times, cooked dates...) goes in the same transaction,
     * so a failure leaves no half-saved recipe behind. A caller that must recognise the recipe later chooses its [id].
     */
    fun saveNew(
        draft: RecipeDraft, sourceKind: SourceKind, snapshot: ImportSnapshot? = null, extras: NewRecipeExtras = NewRecipeExtras(),
        id: String = ids.newId(),
    ): Recipe {
        val now = clock.nowMillis()
        var recipe = draft.toRecipe(id, sourceKind, now).copy(
            attribution = extras.attribution, prepTime = extras.prepTime, cookTime = extras.cookTime,
            rating = extras.rating, archived = extras.archived,
        )
        draft.heroImage?.bytes?.let { bytes ->
            recipe = recipe.copy(heroImage = images.write(id, "hero.${extensionFor(draft.heroImage!!.mimeType)}", bytes))
        }
        db.transaction {
            insertRecipeRow(recipe)
            insertContent(recipe, now)
            if (snapshot != null) saveSnapshot(id, snapshot, now)
            if (extras.tags.isNotEmpty()) setTags(id, extras.tags)
            extras.cooked.forEach { addCooked(id, it.cookedAt, it.note) }
        }
        return get(id)!!
    }

    /** [update] plus the tag set from `recipe.tags`, in one transaction (edit mode's Save). */
    fun saveEdits(recipe: Recipe): Recipe {
        db.transaction {
            update(recipe)
            setTags(recipe.id, recipe.tags)
        }
        return get(recipe.id)!!
    }

    /** Replaces the recipe's fields, tags and content. Cooked events and photos have their own functions. */
    fun update(recipe: Recipe): Recipe {
        val now = clock.nowMillis()
        db.transaction {
            recipes.updateFields(
                recipe.title, recipe.sourceUrl, recipe.sourceKind.name, recipe.provenance.name, recipe.attribution,
                recipe.yield, recipe.prepTime, recipe.cookTime, recipe.totalTime, recipe.description,
                recipe.heroImage, recipe.rating.toLong(), recipe.notes, recipe.archived.toLong(), now, recipe.id,
            )
            content.deleteContentIngredients(recipe.id)
            content.deleteContentGroups(recipe.id)
            content.deleteContentSteps(recipe.id)
            insertContent(recipe, now)
        }
        return get(recipe.id)!!
    }

    /**
     * Stores [bytes] as the recipe's hero image. The one it replaces becomes the first photo in the notes, so nothing is lost.
     * Returns the stored path, or null if the recipe doesn't exist.
     */
    fun setHeroImage(id: String, bytes: ByteArray, mimeType: String = "image/jpeg"): String? {
        val recipe = get(id) ?: return null
        val path = writePhoto(id, bytes, mimeType)
        db.transaction {
            update(recipe.copy(heroImage = path))
            replacePhotos(id, listOfNotNull(recipe.heroImage) + recipe.photos)
        }
        return path
    }

    /** Adds [photos] after those already in the notes. Does nothing if the recipe doesn't exist. */
    fun addPhotos(id: String, photos: List<ByteArray>) {
        val recipe = get(id) ?: return
        val added = photos.map { writePhoto(id, it, ImageHeader.mimeType(it) ?: "image/jpeg") }
        db.transaction { replacePhotos(id, recipe.photos + added) }
    }

    /** Makes the notes photo at [path] the hero image; the one it replaces takes its place in the notes. */
    fun makeHeroImage(id: String, path: String) {
        val recipe = get(id) ?: return
        if (path !in recipe.photos) return
        db.transaction {
            update(recipe.copy(heroImage = path))
            replacePhotos(id, recipe.photos.mapNotNull { if (it == path) recipe.heroImage else it })
        }
    }

    /** Takes the photo at [path] out of the notes and deletes its file. */
    fun removePhoto(id: String, path: String) {
        val recipe = get(id) ?: return
        if (path !in recipe.photos) return
        db.transaction { replacePhotos(id, recipe.photos - path) }
        images.delete(path)
    }

    fun setRating(id: String, rating: Int) {
        require(rating in 0..5) { "rating must be 0..5" }
        recipes.setRating(rating.toLong(), clock.nowMillis(), id)
    }

    fun setArchived(id: String, archived: Boolean) {
        recipes.setArchived(archived.toLong(), clock.nowMillis(), id)
    }

    /** Every tag that some recipe has, archived ones included, in alphabetical order. */
    fun tagsInUse(): List<String> = tagging.tagNamesInUse().executeAsList()

    /** Replaces the tag set. Names are trimmed, blanks dropped, and duplicates ignoring case dropped. */
    fun setTags(id: String, tags: List<String>) {
        val now = clock.nowMillis()
        db.transaction {
            tagging.unlinkAll(id)
            linkTags(id, tags, now)
            recipes.touch(now, id)
        }
    }

    fun addCooked(recipeId: String, cookedAt: Long, note: String?): CookedEvent {
        val eventId = ids.newId()
        val now = clock.nowMillis()
        db.transaction {
            history.insertCooked(eventId, recipeId, cookedAt, note, now)
            recipes.touch(now, recipeId)
        }
        return CookedEvent(eventId, cookedAt, note)
    }

    fun removeCooked(eventId: String) {
        val event = history.cookedById(eventId).executeAsOneOrNull() ?: return
        db.transaction {
            history.deleteCooked(eventId)
            recipes.touch(clock.nowMillis(), event.recipeId)
        }
    }

    fun delete(id: String) {
        db.transaction {
            content.deleteContentIngredients(id)
            content.deleteContentGroups(id)
            content.deleteContentSteps(id)
            tagging.unlinkAll(id)
            history.deleteCookedFor(id)
            history.deleteImportFor(id)
            photos.deletePhotosFor(id)
            recipes.deleteById(id)
        }
        images.deleteRecipe(id)
    }

    // ---- read ----

    fun get(id: String): Recipe? {
        val r = recipes.selectById(id).executeAsOneOrNull() ?: return null
        val ingredientsByGroup = content.ingredientsFor(id).executeAsList().groupBy { it.groupId }
        return Recipe(
            id = r.id,
            title = r.title,
            sourceUrl = r.sourceUrl,
            sourceKind = SourceKind.valueOf(r.sourceKind),
            provenance = Provenance.valueOf(r.provenance),
            attribution = r.attribution,
            yield = r.yield_,
            prepTime = r.prepTime,
            cookTime = r.cookTime,
            totalTime = r.totalTime,
            description = r.description,
            heroImage = r.heroImage,
            rating = r.rating.toInt(),
            notes = r.notes,
            archived = r.archived != 0L,
            tags = tagging.tagNamesFor(id).executeAsList(),
            ingredientGroups = content.groupsFor(id).executeAsList().map { g ->
                IngredientGroup(
                    g.name,
                    ingredientsByGroup[g.id].orEmpty().map {
                        Ingredient(it.raw, it.quantityMin, it.quantityMax, it.unit, it.name, it.preparation, it.category)
                    },
                )
            },
            steps = content.stepsFor(id).executeAsList().map { it.text },
            cooked = history.cookedFor(id).executeAsList().map { CookedEvent(it.id, it.cookedAt, it.note) },
            createdAt = r.createdAt,
            updatedAt = r.updatedAt,
            photos = photos.photosFor(id).executeAsList(),
        )
    }

    fun getImportRecord(recipeId: String): ImportRecord? =
        history.importFor(recipeId).executeAsOneOrNull()?.let {
            ImportRecord(
                it.id, it.recipeId, SourceKind.valueOf(it.kind), it.sourceUrl, it.snapshotText,
                it.snapshotFiles.lines().filter(String::isNotEmpty), it.createdAt,
            )
        }

    /** The library list, newest first, re-emitted whenever a recipe, tag, ingredient or cooked event changes. */
    fun observeLibrary(filter: LibraryFilter = LibraryFilter()): Flow<List<RecipeSummary>> =
        recipes.librarySummaries { id, title, hero, totalTime, rating, archived, kind, created, updated, cookedCount, lastCooked, tags, ingredientText ->
            RecipeSummary(
                id, title, hero, rating.toInt(), archived != 0L, SourceKind.valueOf(kind),
                tags.lines().filter(String::isNotEmpty).sortedBy { it.lowercase() }, cookedCount.toInt(), lastCooked,
                created, updated, ingredientText, totalTime,
            )
        }.asFlow().mapToList(Dispatchers.Default).map { all -> all.filter(filter::matches) }

    // ---- backup and restore ----

    /** Runs [body] in one database transaction, which a [ShoppingRepository] on the same database joins. */
    internal fun <T> inTransaction(body: () -> T): T = db.transactionWithResult { body() }

    /** `updatedAt` by id, for every recipe, archived ones included. */
    internal fun updateTimes(): Map<String, Long> =
        recipes.updateTimes().executeAsList().associate { it.id to it.updatedAt }

    internal fun updateTime(id: String): Long? = recipes.selectById(id).executeAsOneOrNull()?.updatedAt

    internal fun getWithImportRecord(id: String): Pair<Recipe, ImportRecord?>? =
        inTransaction { get(id)?.let { it to getImportRecord(id) } }

    /**
     * Writes [recipe] and [importRecord] exactly as given, replacing whatever is stored under the recipe's id.
     * Unlike the other writes it keeps their timestamps and ids. It touches no files.
     */
    internal fun restore(recipe: Recipe, importRecord: ImportRecord?) {
        val id = recipe.id
        val now = recipe.updatedAt
        db.transaction {
            content.deleteContentIngredients(id)
            content.deleteContentGroups(id)
            content.deleteContentSteps(id)
            tagging.unlinkAll(id)
            history.deleteCookedFor(id)
            history.deleteImportFor(id)
            photos.deletePhotosFor(id)
            recipes.deleteById(id)
            insertRecipeRow(recipe)
            insertContent(recipe, now)
            linkTags(id, recipe.tags, now)
            insertPhotos(id, recipe.photos, now)
            recipe.cooked.forEach { history.insertCooked(it.id, id, it.cookedAt, it.note, now) }
            importRecord?.let {
                history.insertImport(
                    it.id, id, it.kind.name, it.sourceUrl, it.snapshotText, it.snapshotFiles.joinToString("\n"),
                    it.createdAt, it.createdAt,
                )
            }
        }
    }

    // ---- settings (key-value) ----

    fun getSetting(key: String): String? = settings.get(key).executeAsOneOrNull()
    fun putSetting(key: String, value: String) = settings.put(key, value, clock.nowMillis())
    fun removeSetting(key: String) = settings.remove(key)

    // ---- internals ----

    private fun insertRecipeRow(r: Recipe) = recipes.insert(
        r.id, r.title, r.sourceUrl, r.sourceKind.name, r.provenance.name, r.attribution, r.yield, r.prepTime,
        r.cookTime, r.totalTime, r.description, r.heroImage, r.rating.toLong(), r.notes, r.archived.toLong(),
        r.createdAt, r.updatedAt,
    )

    /** Links the named tags, creating those that don't exist yet. */
    private fun linkTags(recipeId: String, tags: List<String>, now: Long) {
        tags.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.forEach { name ->
            val tagId = tagging.tagByName(name).executeAsOneOrNull()?.id
                ?: ids.newId().also { tagging.insertTag(it, name, now) }
            tagging.link(recipeId, tagId, now)
        }
    }

    private fun insertContent(r: Recipe, now: Long) {
        r.ingredientGroups.forEachIndexed { gi, g ->
            val groupId = ids.newId()
            content.insertGroup(groupId, r.id, gi.toLong(), g.name, now)
            g.ingredients.forEachIndexed { ii, i ->
                // position is per recipe so one ordered query returns every ingredient
                content.insertIngredient(
                    ids.newId(), groupId, r.id, (gi * 10_000 + ii).toLong(), i.raw, i.quantityMin, i.quantityMax,
                    i.unit, i.name, i.preparation, i.category, now,
                )
            }
        }
        r.steps.forEachIndexed { si, text -> content.insertStep(ids.newId(), r.id, si.toLong(), text, now) }
    }

    private fun saveSnapshot(recipeId: String, snapshot: ImportSnapshot, now: Long) {
        val paths = snapshot.files.map { (name, bytes) -> images.write(recipeId, name, bytes) }
        history.insertImport(
            ids.newId(), recipeId, snapshot.kind.name, snapshot.sourceUrl, snapshot.text,
            paths.joinToString("\n"), now, now,
        )
    }

    private fun extensionFor(mime: String) = when (mime.lowercase()) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        else -> "jpg"
    }

    /** A name of its own for every picture, so that none overwrites another and a path always means the same picture. */
    private fun writePhoto(recipeId: String, bytes: ByteArray, mimeType: String): String =
        images.write(recipeId, "photos/${ids.newId()}.${extensionFor(mimeType)}", bytes)

    private fun replacePhotos(recipeId: String, paths: List<String>) {
        val now = clock.nowMillis()
        photos.deletePhotosFor(recipeId)
        insertPhotos(recipeId, paths, now)
        recipes.touch(now, recipeId)
    }

    private fun insertPhotos(recipeId: String, paths: List<String>, now: Long) =
        paths.distinct().forEachIndexed { i, path -> photos.insertPhoto(recipeId, path, i.toLong(), now) }

    private fun Boolean.toLong() = if (this) 1L else 0L
}
