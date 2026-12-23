package com.recipeapp.importer.ai

import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.RecipeDraft

interface RecipeAiProvider {
    fun capabilities(): AiCapabilities
    suspend fun fromText(text: String, sourceUrl: String?): AiResult
    suspend fun fromImages(images: List<ImageRef>, sourceUrl: String?): AiResult
    suspend fun fromVideoUrl(url: String): AiResult
}

data class AiCapabilities(
    val isCloud: Boolean,
    val text: Boolean,
    val images: Boolean,
    val video: Boolean,
)

sealed interface AiResult {
    data class Ok(val draft: RecipeDraft) : AiResult
    data class Failure(val kind: AiFailureKind, val detail: String) : AiResult
}

enum class AiFailureKind { QUOTA, AUTH, BAD_RESPONSE, NETWORK, UNSUPPORTED }
