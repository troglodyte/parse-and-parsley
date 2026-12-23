package com.recipeapp.app

import kotlinx.serialization.Serializable

@Serializable data object Library
@Serializable data class RecipeDetail(val id: String)
@Serializable data object Import
@Serializable data object Review
@Serializable data object Settings
@Serializable data class RecipeEdit(val id: String)
@Serializable data object Shopping
