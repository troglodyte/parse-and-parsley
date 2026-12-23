package com.recipeapp.importer.ai

import com.recipeapp.importer.model.ImageRef
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GeminiCloudProviderTest {
    private val recipe = """{"title":"Chicken","ingredientGroups":[{"name":null,"items":["1 chicken"]}],"steps":["Cook"]}"""
    private fun okBody(text: String = recipe): String =
        buildString {
            append("""{"candidates":[{"content":{"parts":[{"text":""")
            append(kotlinx.serialization.json.JsonPrimitive(text).toString())
            append("""}]}}]}""")
        }

    private class Fixture(val http: HttpClient, val requests: MutableList<HttpRequestData>)

    private fun fixture(status: HttpStatusCode = HttpStatusCode.OK, body: String, throws: Throwable? = null): Fixture {
        val requests = mutableListOf<HttpRequestData>()
        val engine = MockEngine { req ->
            requests += req
            if (throws != null) throw throws
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return Fixture(HttpClient(engine), requests)
    }

    private fun HttpRequestData.json(): JsonObject =
        Json.parseToJsonElement((body as TextContent).text).jsonObject

    private fun provider(f: Fixture) = GeminiCloudProvider("SECRET-KEY", "gemini-test", f.http)

    @Test fun capabilities() {
        assertEquals(AiCapabilities(true, true, true, true), provider(fixture(body = "")).capabilities())
    }

    @Test fun videoRequestShape() = runTest {
        val f = fixture(body = okBody())
        val result = provider(f).fromVideoUrl("https://www.youtube.com/watch?v=UuDhT3vmtxs")
        assertIs<AiResult.Ok>(result)
        assertEquals("Chicken", result.draft.title)
        val req = f.requests.single()
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-test:generateContent", req.url.toString())
        assertEquals("SECRET-KEY", req.headers["x-goog-api-key"])
        val json = req.json()
        val cfg = json["generationConfig"]!!.jsonObject
        assertEquals("application/json", cfg["responseMimeType"]!!.jsonPrimitive.content)
        assertNotNull(cfg["responseSchema"])
        assertEquals("MEDIA_RESOLUTION_LOW", cfg["mediaResolution"]!!.jsonPrimitive.content)
        val parts = json["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        assertEquals(
            "https://www.youtube.com/watch?v=UuDhT3vmtxs",
            parts[0].jsonObject["file_data"]!!.jsonObject["file_uri"]!!.jsonPrimitive.content,
        )
        assertTrue(parts.any { it.jsonObject["text"]?.jsonPrimitive?.content == RecipeJsonContract.prompt })
    }

    @Test fun textRequestHasNoMediaResolution() = runTest {
        val f = fixture(body = okBody())
        assertIs<AiResult.Ok>(provider(f).fromText("some recipe", "u"))
        val cfg = f.requests.single().json()["generationConfig"]!!.jsonObject
        assertNull(cfg["mediaResolution"])
        val parts = f.requests.single().json()["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        assertTrue(parts.any { it.jsonObject["text"]?.jsonPrimitive?.content == "some recipe" })
    }

    @Test fun imagesAreInlineBase64() = runTest {
        val f = fixture(body = okBody())
        val img = ImageRef("1", "image/png", byteArrayOf(1, 2, 3), null)
        assertIs<AiResult.Ok>(provider(f).fromImages(listOf(img), null))
        val parts = f.requests.single().json()["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        val inline = parts.mapNotNull { it.jsonObject["inline_data"]?.jsonObject }.single()
        assertEquals("image/png", inline["mime_type"]!!.jsonPrimitive.content)
        assertEquals("AQID", inline["data"]!!.jsonPrimitive.content)
    }

    @Test fun imagesWithoutBytesUnsupported() = runTest {
        val f = fixture(body = okBody())
        val r = provider(f).fromImages(listOf(ImageRef("1", "image/png", null, "http://x")), null)
        assertEquals(AiFailureKind.UNSUPPORTED, assertIs<AiResult.Failure>(r).kind)
        assertTrue(f.requests.isEmpty())
    }

    private suspend fun kindOf(f: Fixture): AiResult.Failure =
        assertIs<AiResult.Failure>(provider(f).fromText("x", null))

    @Test fun quota() = runTest {
        assertEquals(AiFailureKind.QUOTA, kindOf(fixture(HttpStatusCode.TooManyRequests, "{}")).kind)
    }

    @Test fun auth() = runTest {
        for (s in listOf(HttpStatusCode.BadRequest, HttpStatusCode.Forbidden)) {
            val r = kindOf(fixture(s, """{"error":{"details":[{"reason":"API_KEY_INVALID"}]}}"""))
            assertEquals(AiFailureKind.AUTH, r.kind)
        }
    }

    @Test fun badResponses() = runTest {
        assertEquals(AiFailureKind.BAD_RESPONSE, kindOf(fixture(body = "not json")).kind)
        assertEquals(AiFailureKind.BAD_RESPONSE, kindOf(fixture(body = okBody("""{"foo":1}"""))).kind)
        assertEquals(AiFailureKind.BAD_RESPONSE, kindOf(fixture(body = okBody("not json"))).kind)
        assertEquals(AiFailureKind.BAD_RESPONSE, kindOf(fixture(body = """{"candidates":[]}""")).kind)
        assertEquals(AiFailureKind.BAD_RESPONSE, kindOf(fixture(HttpStatusCode.BadRequest, "{}")).kind)
    }

    @Test fun networkErrorsDoNotThrowAndDoNotLeakKey() = runTest {
        val r = kindOf(fixture(body = "", throws = RuntimeException("boom SECRET-KEY")))
        assertEquals(AiFailureKind.NETWORK, r.kind)
        assertFalse("SECRET-KEY" in r.detail)
        assertEquals(AiFailureKind.NETWORK, kindOf(fixture(HttpStatusCode.ServiceUnavailable, "{}")).kind)
    }

    @Test fun cancellationIsRethrown() = runTest {
        val f = fixture(body = "", throws = kotlinx.coroutines.CancellationException("c"))
        try {
            provider(f).fromText("x", null)
            error("expected cancellation")
        } catch (e: kotlinx.coroutines.CancellationException) {
            assertEquals("c", e.message)
        }
    }

    private class Retrying(val http: HttpClient, val requests: MutableList<HttpRequestData>, val delays: MutableList<Pair<Int, Long?>>) {
        fun provider() = GeminiCloudProvider("SECRET-KEY", "gemini-test", http) { a, r -> delays += a to r }
    }

    private fun retrying(vararg statuses: Int, headers: io.ktor.http.Headers = headersOf()): Retrying {
        val requests = mutableListOf<HttpRequestData>()
        val queue = statuses.toMutableList()
        val engine = MockEngine { req ->
            requests += req
            val s = queue.removeFirst()
            val h = io.ktor.http.HeadersBuilder().apply { appendAll(headers); append(HttpHeaders.ContentType, "application/json") }.build()
            respond(if (s == 200) okBody() else "{}", HttpStatusCode.fromValue(s), h)
        }
        return Retrying(HttpClient(engine), requests, mutableListOf())
    }

    @Test fun retriesTransientThenSucceeds() = runTest {
        val r = retrying(503, 503, 200)
        assertIs<AiResult.Ok>(r.provider().fromText("x", null))
        assertEquals(3, r.requests.size)
        assertEquals(listOf<Pair<Int, Long?>>(1 to null, 2 to null), r.delays)
    }

    @Test fun exhaustedServerErrorIsNetworkAfterFourAttempts() = runTest {
        val r = retrying(503, 503, 503, 503)
        val f = assertIs<AiResult.Failure>(r.provider().fromText("x", null))
        assertEquals(AiFailureKind.NETWORK, f.kind)
        assertEquals("HTTP 503 after 4 attempts", f.detail)
        assertEquals(4, r.requests.size)
        assertEquals(3, r.delays.size)
    }

    private fun timingOut(timeouts: Int): Retrying {
        val requests = mutableListOf<HttpRequestData>()
        var remaining = timeouts
        val engine = MockEngine { req ->
            requests += req
            if (remaining-- > 0) throw HttpRequestTimeoutException("https://example.test", 1L)
            respond(okBody(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        return Retrying(HttpClient(engine), requests, mutableListOf())
    }

    @Test fun timeoutIsRetriedThenSucceeds() = runTest {
        val r = timingOut(2)
        assertIs<AiResult.Ok>(r.provider().fromText("x", null))
        assertEquals(3, r.requests.size)
        assertEquals(2, r.delays.size)
    }

    @Test fun exhaustedTimeoutIsNetwork() = runTest {
        val r = timingOut(10)
        val f = assertIs<AiResult.Failure>(r.provider().fromText("x", null))
        assertEquals(AiFailureKind.NETWORK, f.kind)
        assertEquals("timeout after 4 attempts", f.detail)
        assertEquals(4, r.requests.size)
    }

    @Test fun coroutineCancellationIsNotRetried() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val http = HttpClient(MockEngine { req -> requests += req; throw kotlinx.coroutines.CancellationException("cancelled") })
        val p = GeminiCloudProvider("SECRET-KEY", "gemini-test", http) { _, _ -> }
        assertFailsWith<kotlinx.coroutines.CancellationException> { p.fromText("x", null) }
        assertEquals(1, requests.size)
    }

    @Test fun exhaustedRateLimitIsQuota() = runTest {
        val r = retrying(429, 429, 429, 429)
        assertEquals(AiFailureKind.QUOTA, assertIs<AiResult.Failure>(r.provider().fromText("x", null)).kind)
        assertEquals(4, r.requests.size)
    }

    @Test fun clientErrorsAreNotRetried() = runTest {
        for (s in listOf(400, 401, 403)) {
            val r = retrying(s)
            assertIs<AiResult.Failure>(r.provider().fromText("x", null))
            assertEquals(1, r.requests.size)
            assertTrue(r.delays.isEmpty())
        }
    }

    @Test fun retryAfterHeaderIsPassedToDelay() = runTest {
        val r = retrying(429, 200, headers = headersOf(HttpHeaders.RetryAfter, "7"))
        assertIs<AiResult.Ok>(r.provider().fromText("x", null))
        assertEquals(listOf<Pair<Int, Long?>>(1 to 7L), r.delays)
    }
}
