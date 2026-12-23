package com.recipeapp.importer.ai

/** A small on-device text model (Gemini Nano on Android). The seam that keeps [OnDeviceAiProvider] testable on the JVM. */
interface LocalTextModel {
    /** Input plus output tokens the model accepts in one request. */
    suspend fun tokenLimit(): Int

    suspend fun countTokens(prompt: String): Int

    /** @throws LocalModelException on any model failure. */
    suspend fun generate(prompt: String, maxOutputTokens: Int): String
}

class LocalModelException(val kind: AiFailureKind, detail: String) : Exception(detail)
