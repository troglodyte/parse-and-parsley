package com.recipeapp.core.data

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.recipeapp.core.db.RecipeDatabase

/** Opens the database file at [path], creating or upgrading its schema as needed; used by the desktop harness. */
fun openJvmDatabase(path: String): RecipeDatabase {
    val driver = JdbcSqliteDriver("jdbc:sqlite:$path")
    val database = RecipeDatabase(driver)
    val version = driver.userVersion()
    val target = RecipeDatabase.Schema.version
    if (version == 0L) {
        RecipeDatabase.Schema.create(driver)
        driver.setUserVersion(target)
    } else if (version < target) {
        // One transaction, so a failed upgrade leaves the old schema and version in place.
        database.transaction {
            RecipeDatabase.Schema.migrate(driver, version, target)
            driver.setUserVersion(target)
        }
    }
    return database
}

private fun SqlDriver.userVersion(): Long = executeQuery(null, "PRAGMA user_version", { c ->
    QueryResult.Value(if (c.next().value) c.getLong(0) ?: 0L else 0L)
}, 0).value

private fun SqlDriver.setUserVersion(version: Long) {
    execute(null, "PRAGMA user_version = $version", 0)
}
