package com.recipeapp.core

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.recipeapp.core.data.Clock
import com.recipeapp.core.data.IdGenerator
import com.recipeapp.core.data.RecipeRepository
import com.recipeapp.core.db.RecipeDatabase
import com.recipeapp.core.files.ImageStore
import com.recipeapp.importer.model.Ingredient
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.Quantity
import com.recipeapp.importer.model.RecipeDraft
import java.nio.file.Files

class FakeClock(var now: Long = 1_000) : Clock {
    override fun nowMillis(): Long = now
    fun advance(ms: Long = 10) { now += ms }
}

class SeqIds : IdGenerator {
    private var n = 0
    override fun newId(): String = "id-${++n}"
}

class Env {
    val clock = FakeClock()
    val dir = Files.createTempDirectory("imagestore").toFile()
    val images = ImageStore(dir.absolutePath)
    val db = RecipeDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { RecipeDatabase.Schema.create(it) })
    val repo = RecipeRepository(db, images, clock, SeqIds())
}

fun draft(
    title: String = "Pancakes",
    ingredients: List<String> = listOf("2 cups flour", "1 egg"),
    heroBytes: ByteArray? = null,
) = RecipeDraft(
    title = title,
    yield = "4 servings",
    totalTime = "30 min",
    description = "Fluffy.",
    ingredientGroups = listOf(
        IngredientGroup(
            null,
            ingredients.mapIndexed { i, raw ->
                Ingredient(raw, if (i == 0) Quantity(2.0, 3.0) else null, if (i == 0) "cups" else null, raw, null)
            },
        ),
        IngredientGroup("Topping", listOf(Ingredient("maple syrup", null, null, "maple syrup", "warmed"))),
    ),
    steps = listOf("Mix.", "Fry."),
    notes = listOf("Rest the batter.", "Double for a crowd."),
    sourceUrl = "https://example.com/pancakes",
    heroImage = heroBytes?.let { com.recipeapp.importer.model.ImageRef("h", "image/png", it, null) },
    provenance = Provenance.TEXT_RULES,
)
