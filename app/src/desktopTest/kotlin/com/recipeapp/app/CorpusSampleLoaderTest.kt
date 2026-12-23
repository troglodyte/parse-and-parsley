package com.recipeapp.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.db.RecipeDatabase
import com.recipeapp.core.files.ImageStore
import com.recipeapp.core.model.LibraryFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CorpusSampleLoaderTest {
    private val expected = File(System.getProperty("corpus.dir"), "expected")
    private val repo = RecipeRepository(
        RecipeDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { RecipeDatabase.Schema.create(it) }),
        ImageStore(Files.createTempDirectory("loader").toFile().absolutePath),
    )

    @Test fun loadsEveryExpectedRecipeOnce() = runTest {
        val n = expected.listFiles { f -> f.extension == "json" }!!.size
        assertTrue(n > 0)
        val loader = CorpusSampleLoader(repo, expected)
        assertEquals(CorpusSampleLoader.Result(added = n, skipped = 0), loader.load())
        assertEquals(n, repo.observeLibrary(LibraryFilter()).first().size)
        assertEquals(CorpusSampleLoader.Result(added = 0, skipped = n), loader.load())
        assertEquals(n, repo.observeLibrary(LibraryFilter()).first().size)
    }

    @Test fun missingDirectoryLoadsNothing() = runTest {
        assertEquals(CorpusSampleLoader.Result(0, 0), CorpusSampleLoader(repo, File("/nonexistent")).load())
    }
}
