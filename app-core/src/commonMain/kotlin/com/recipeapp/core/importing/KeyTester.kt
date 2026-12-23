package com.recipeapp.core.importing

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlin.coroutines.cancellation.CancellationException

/** Outcome of [KeyTester.test]. [message] is plain words for the Settings screen and never contains the key. */
sealed interface KeyTestResult {
    val message: String

    data object Ok : KeyTestResult {
        override val message = "The key works."
    }

    data object Invalid : KeyTestResult {
        override val message = "Google did not accept this key. Check that you copied all of it, or make a new one in AI Studio."
    }

    data object QuotaExceeded : KeyTestResult {
        override val message = "The key is valid, but its free limit is used up for now. Try again later."
    }

    data object Network : KeyTestResult {
        override val message = "Could not reach Google. Check your internet connection and try again."
    }

    data class Other(val status: Int?) : KeyTestResult {
        override val message = "Something unexpected happened" + (status?.let { " (HTTP $it)" } ?: "") + ". Try again later."
    }
}

/**
 * Checks a key with one cheap `models.get` request (no tokens used). The key goes in the `x-goog-api-key` header only,
 * and nothing derived from the response body is returned.
 */
class KeyTester(private val http: HttpClient, private val model: String = DEFAULT_MODEL) {

    suspend fun test(key: String): KeyTestResult {
        val status: Int
        val body: String
        try {
            val response = http.get("$BASE/$model") { header("x-goog-api-key", key) }
            status = response.status.value
            body = if (status == 400) response.bodyAsText() else ""
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return KeyTestResult.Network
        }
        return when {
            status in 200..299 -> KeyTestResult.Ok
            status == 401 || status == 403 || (status == 400 && "API_KEY_INVALID" in body) -> KeyTestResult.Invalid
            status == 429 -> KeyTestResult.QuotaExceeded
            status >= 500 -> KeyTestResult.Network
            else -> KeyTestResult.Other(status)
        }
    }

    companion object {
        const val DEFAULT_MODEL = "gemini-2.5-flash"
        private const val BASE = "https://generativelanguage.googleapis.com/v1beta/models"
    }
}
