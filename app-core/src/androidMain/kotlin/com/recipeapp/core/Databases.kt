package com.recipeapp.core.data

import android.content.Context
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.recipeapp.core.db.RecipeDatabase

/** The app's database; the Android driver creates and migrates the schema itself. */
fun openAndroidDatabase(context: Context, name: String = "recipes.db"): RecipeDatabase =
    RecipeDatabase(AndroidSqliteDriver(RecipeDatabase.Schema, context.applicationContext, name))
