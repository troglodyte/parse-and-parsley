package com.recipeapp.core.keys

import com.recipeapp.core.importing.KeyTestResult
import com.recipeapp.core.importing.KeyTester
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.io.IOException
import javax.crypto.KeyGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val KEY = "AIzaSy-SECRET-key-123"

class KeyVaultTest {
    @Test fun envPresent() {
        val v = EnvKeyVault { if (it == "GEMINI_API_KEY") "  $KEY \n" else null }
        assertEquals(KEY, v.apiKey())
        assertTrue(v.hasKey())
    }

    @Test fun envAbsentOrBlank() {
        assertNull(EnvKeyVault { null }.apiKey())
        val blank = EnvKeyVault { "   " }
        assertNull(blank.apiKey())
        assertFalse(blank.hasKey())
    }

    @Test fun saveAndClearThrowWithoutKey() {
        val v = EnvKeyVault { KEY }
        val e1 = assertFailsWith<UnsupportedOperationException> { v.save("x") }
        val e2 = assertFailsWith<UnsupportedOperationException> { v.clear() }
        assertTrue("GEMINI_API_KEY" in e1.message!!)
        assertTrue("GEMINI_API_KEY" in e2.message!!)
        assertFalse(KEY in e1.message!! + e2.message!!)
    }

    @Test fun toStringsAreRedacted() {
        assertFalse(KEY in EnvKeyVault { KEY }.toString())
        assertFalse(KEY in GcmSealer { aes() }.toString())
    }

    private fun aes() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test fun sealerRoundTripsAndHidesPlaintext() {
        val k = aes()
        val s = GcmSealer { k }
        val sealed = s.seal(KEY)
        assertFalse(KEY in sealed)
        assertEquals(KEY, s.open(sealed))
        assertNotEquals(sealed, s.seal(KEY)) // fresh IV each time
    }

    @Test fun sealerReturnsNullOnWrongKeyCorruptionAndJunk() {
        val sealed = GcmSealer { aes() }.seal(KEY)
        val other = GcmSealer { aes() }
        assertNull(other.open(sealed))
        val k = aes()
        val s = GcmSealer { k }
        val good = s.seal(KEY)
        val bytes = java.util.Base64.getDecoder().decode(good)
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        assertNull(s.open(java.util.Base64.getEncoder().encodeToString(bytes)))
        assertNull(s.open("not base64 !!"))
        assertNull(s.open(""))
        assertNull(s.open("AAAA"))
    }

    private fun tester(status: HttpStatusCode, body: String = "{}", fail: Boolean = false): Pair<KeyTester, MutableList<io.ktor.client.request.HttpRequestData>> {
        val seen = mutableListOf<io.ktor.client.request.HttpRequestData>()
        val engine = MockEngine { req ->
            seen += req
            if (fail) throw IOException("boom $KEY")
            respond(body, status, io.ktor.http.headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return KeyTester(HttpClient(engine)) to seen
    }

    private suspend fun run(status: HttpStatusCode, body: String = "{}", fail: Boolean = false): KeyTestResult {
        val (t, seen) = tester(status, body, fail)
        val r = t.test(KEY)
        assertFalse(KEY in r.message)
        assertFalse(KEY in r.toString())
        seen.forEach {
            assertFalse(KEY in it.url.toString())
            if (!fail) assertEquals(KEY, it.headers["x-goog-api-key"])
        }
        return r
    }

    @Test fun ok() = runTest { assertEquals(KeyTestResult.Ok, run(HttpStatusCode.OK)) }

    @Test fun invalid400() = runTest {
        assertEquals(KeyTestResult.Invalid, run(HttpStatusCode.BadRequest, """{"error":{"details":[{"reason":"API_KEY_INVALID"}]}}"""))
    }

    @Test fun invalid403() = runTest { assertEquals(KeyTestResult.Invalid, run(HttpStatusCode.Forbidden)) }

    @Test fun quota() = runTest { assertEquals(KeyTestResult.QuotaExceeded, run(HttpStatusCode.TooManyRequests)) }

    @Test fun networkError() = runTest { assertEquals(KeyTestResult.Network, run(HttpStatusCode.OK, fail = true)) }

    @Test fun serverError() = runTest { assertEquals(KeyTestResult.Network, run(HttpStatusCode.ServiceUnavailable)) }

    @Test fun other() = runTest { assertEquals(KeyTestResult.Other(404), run(HttpStatusCode.NotFound)) }
}
