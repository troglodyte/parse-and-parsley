package com.recipeapp.core.importing

import com.recipeapp.core.files.ImageHeader
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray
import kotlin.coroutines.cancellation.CancellationException

/**
 * Downloads a hero image whose URL came from page or file content, not from the user, so it is untrusted:
 * http(s) only, public addresses only (checked again on every redirect hop), a size cap enforced while
 * streaming, a pixel cap read from the image header (unknown formats are refused), and an overall timeout. Any failure returns null; a missing image is never an import error.
 * DNS can still change between the check and the connect (rebinding); for a GET whose body is kept only
 * when it is an image, that residual risk is accepted.
 */
internal class HeroImageFetcher(
    http: HttpClient,
    private val guard: PublicHostGuard = PublicHostGuard(),
    private val maxBytes: Int = MAX_BYTES,
) {
    class Image(val mimeType: String, val bytes: ByteArray)

    private val client = http.config { followRedirects = false }

    suspend fun fetch(url: String): Image? = try {
        // Real-time timeout on IO, independent of the caller's dispatcher (and of virtual time in tests).
        withContext(Dispatchers.IO) { withTimeoutOrNull(TIMEOUT_MS) { follow(url) } }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun follow(start: String): Image? =
        (guardedGet(client, guard, start, MAX_REDIRECTS) { response ->
            if (response.status.isSuccess()) read(response) else null
        } as? Guarded.Done)?.value

    private suspend fun read(response: io.ktor.client.statement.HttpResponse): Image? {
        val mime = response.headers[HttpHeaders.ContentType]?.substringBefore(';')?.trim()?.lowercase()
        if (mime == null || !mime.startsWith("image/")) return null
        val declared = response.contentLength()
        if (declared != null && declared > maxBytes) return null
        val bytes = response.bodyAsChannel().readRemaining(maxBytes + 1L).readByteArray()
        if (bytes.isEmpty() || bytes.size > maxBytes) return null
        // A small file can declare a huge bitmap; refuse before anything decodes it.
        return if (ImageHeader.isSafe(bytes)) Image(mime, bytes) else null
    }

    companion object {
        const val MAX_BYTES = 10 * 1024 * 1024
        const val MAX_REDIRECTS = 3
        const val TIMEOUT_MS = 20_000L
    }
}
