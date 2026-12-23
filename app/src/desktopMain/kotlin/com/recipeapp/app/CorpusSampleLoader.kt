package com.recipeapp.app

import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.model.LibraryFilter
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Desktop debug aid: saves each JSON file in `corpus/expected` (a serialized [RecipeDraft]) into the repository,
 * skipping titles that are already in the library, so pressing it twice doesn't duplicate.
 * The source kind comes from the file-name prefix (`pdf-` = PDF, `youtube-` = YouTube, otherwise web).
 */
class CorpusSampleLoader(private val repo: RecipeRepository, private val expectedDir: File) {
    data class Result(val added: Int, val skipped: Int)

    suspend fun load(): Result {
        val files = expectedDir.listFiles { f -> f.extension == "json" }?.sortedBy { it.name }.orEmpty()
        val existing = (repo.observeLibrary(LibraryFilter()).first() + repo.observeLibrary(LibraryFilter(archived = true)).first())
            .map { it.title }.toMutableSet()
        var added = 0
        var skipped = 0
        for (file in files) {
            val draft = json.decodeFromString<RecipeDraft>(file.readText())
            if (!existing.add(draft.title)) { skipped++; continue }
            repo.saveNew(draft, kindFor(file.name))
            added++
        }
        return Result(added, skipped)
    }

    private fun kindFor(name: String) = when {
        name.startsWith("pdf-") -> SourceKind.PDF
        name.startsWith("youtube-") -> SourceKind.YOUTUBE
        else -> SourceKind.WEB
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
