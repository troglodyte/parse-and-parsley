package com.recipeapp.core

import com.recipeapp.core.data.openJvmDatabase
import com.recipeapp.core.db.RecipeDatabase
import java.io.File
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class JvmDatabaseTest {
    private fun newFile(): String = Files.createTempDirectory("db").resolve("recipes.db").toString()

    @Test
    fun `a file database keeps data across reopen and creates the schema once`() {
        val file = newFile()
        openJvmDatabase(file).settingQueries.put("a", "1", 5)
        val reopened = openJvmDatabase(file)
        assertEquals("1", reopened.settingQueries.get("a").executeAsOne())
        assertEquals(RecipeDatabase.Schema.version, userVersion(file))
        insertShoppingItem(file)
    }

    @Test
    fun `upgrading a version 1 database keeps every row and adds the later tables`() {
        val file = v1Database()
        val before = v1Rows(file)
        assertTrue(before.values.all { it.size == 1 }, "expected one row in every v1 table: $before")

        openJvmDatabase(file)

        assertEquals(before, v1Rows(file))
        assertEquals(3, RecipeDatabase.Schema.version)
        assertEquals(3, userVersion(file))
        insertShoppingItem(file)
    }

    @Test
    fun `an upgraded database keeps its data when reopened`() {
        val file = v1Database()
        openJvmDatabase(file)
        insertShoppingItem(file)
        val before = v1Rows(file)

        val reopened = openJvmDatabase(file)

        assertEquals(before, v1Rows(file))
        assertEquals("Pancakes", reopened.recipeQueries.selectById("r1").executeAsOne().title)
        assertEquals(1, query(file, "SELECT id FROM ShoppingItem").size)
        assertEquals(3, userVersion(file))
    }

    @Test
    fun `an upgraded database has the same schema as a fresh one`() {
        val upgraded = v1Database()
        openJvmDatabase(upgraded)
        val fresh = newFile()
        openJvmDatabase(fresh)

        assertEquals(schemaOf(fresh), schemaOf(upgraded))
        for (table in listOf("CategoryOverride", "RecipePhoto")) assertTrue(schemaOf(fresh).any { table in it })
    }

    @Test
    fun `a migration that fails part way changes nothing`() {
        val file = v1Database()
        // Makes the second CREATE TABLE of the migration fail, after the first has run.
        connect(file) { it.createStatement().execute("CREATE TABLE CategoryOverride (id TEXT)") }
        val before = schemaOf(file)

        assertFails { openJvmDatabase(file) }

        assertEquals(before, schemaOf(file))
        assertEquals(1, userVersion(file))
    }

    private fun <T> connect(file: String, block: (Connection) -> T): T =
        DriverManager.getConnection("jdbc:sqlite:$file").use(block)

    private fun query(file: String, sql: String): List<List<String?>> = connect(file) { c ->
        c.createStatement().executeQuery(sql).use { r ->
            buildList {
                while (r.next()) add((1..r.metaData.columnCount).map { r.getString(it) })
            }
        }
    }

    private fun userVersion(file: String): Long = query(file, "PRAGMA user_version").single().single()!!.toLong()

    /** Every table and index with its definition, ignoring comments and layout. */
    private fun schemaOf(file: String): List<String> =
        query(file, "SELECT type, name, tbl_name, sql FROM sqlite_master ORDER BY type, name").map { row ->
            row.joinToString(" | ") { value ->
                value.orEmpty()
                    .replace(Regex("--[^\n]*"), "")
                    .replace(Regex("\\s+"), " ")
                    .replace(Regex(" ?([(),]) ?"), "$1")
                    .trim()
            }
        }

    private val v1Tables = listOf(
        "Recipe", "IngredientGroup", "Ingredient", "Step", "Tag", "RecipeTag", "CookedEvent", "ImportRecord", "Setting",
    )

    private fun v1Rows(file: String) = v1Tables.associateWith { query(file, "SELECT * FROM $it") }

    private fun insertShoppingItem(file: String) = connect(file) {
        it.createStatement().execute(
            "INSERT INTO ShoppingItem(id, raw, sortKey, updatedAt) VALUES ('s1', '2 onions', 1, 1)",
        )
    }

    /** A database as the previous release left it: the captured v1 schema, `user_version` 1 and one recipe. */
    private fun v1Database(): String {
        val file = newFile()
        val schema = File(javaClass.getResource("/schema-v1.sql")!!.toURI()).readText()
            .replace(Regex("--[^\n]*"), "")
        val rows = listOf(
            "INSERT INTO Recipe(id, title, sourceKind, provenance, rating, notes, createdAt, updatedAt) " +
                "VALUES ('r1', 'Pancakes', 'TEXT', 'TEXT_RULES', 4, 'Rest.', 1, 2)",
            "INSERT INTO IngredientGroup VALUES ('g1', 'r1', 0, NULL, 2)",
            "INSERT INTO Ingredient(id, groupId, recipeId, position, raw, updatedAt) " +
                "VALUES ('i1', 'g1', 'r1', 0, '2 cups flour', 2)",
            "INSERT INTO Step VALUES ('p1', 'r1', 0, 'Mix.', 2)",
            "INSERT INTO Tag VALUES ('t1', 'Breakfast', 2)",
            "INSERT INTO RecipeTag VALUES ('r1', 't1', 2)",
            "INSERT INTO CookedEvent VALUES ('c1', 'r1', 3, 'good', 3)",
            "INSERT INTO ImportRecord(id, recipeId, kind, createdAt, updatedAt) VALUES ('m1', 'r1', 'TEXT', 1, 1)",
            "INSERT INTO Setting VALUES ('a', '1', 1)",
            "PRAGMA user_version = 1",
        )
        connect(file) { c ->
            val statement = c.createStatement()
            (schema.split(";").filter { it.isNotBlank() } + rows).forEach { statement.execute(it) }
        }
        return file
    }
}
