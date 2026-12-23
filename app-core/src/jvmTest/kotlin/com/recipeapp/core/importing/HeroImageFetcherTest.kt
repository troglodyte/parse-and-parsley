package com.recipeapp.core.importing

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.test.runTest
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HeroImageFetcherTest {
    private fun pngHeader(w: Int, h: Int) = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 0x49, 0x48, 0x44, 0x52) +
        java.nio.ByteBuffer.allocate(8).putInt(w).putInt(h).array() + byteArrayOf(8, 6, 0, 0, 0)
    private val png = pngHeader(4, 4)
    private val requests = mutableListOf<String>()

    /** Fake DNS: no test touches the network. Unknown hosts resolve to a public address. */
    private val dns = mapOf("intranet.example.com" to "10.0.0.5", "v6.example.com" to "fd00::1")
    private val resolve: suspend (String) -> List<InetAddress> =
        { host -> listOf(InetAddress.getByName(dns[host] ?: if (host[0].isDigit() || ':' in host) host else "93.184.216.34")) }

    private fun fetcher(maxBytes: Int = 100, engine: MockEngine = MockEngine { req ->
        requests += req.url.toString()
        when (req.url.encodedPath) {
            "/big" -> respond(ByteArray(101), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))
            "/stream" -> respond(ByteReadChannel(ByteArray(500)), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))
            "/to-private" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "http://192.168.1.1/admin.png"))
            "/to-public" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://cdn.example.com/p.png"))
            "/loop" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://img.example.com/loop"))
            "/bomb" -> respond(pngHeader(100_000, 100_000), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))
            "/garbage" -> respond(ByteArray(40) { 7 }, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png"))
            else -> respond(png, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "image/png; charset=binary"))
        }
    }) = HeroImageFetcher(HttpClient(engine), PublicHostGuard(resolve), maxBytes)

    @Test fun downloadsPublicHttpsImage() = runTest {
        val got = fetcher().fetch("https://img.example.com/p.png")!!
        assertEquals("image/png", got.mimeType)
        assertContentEquals(png, got.bytes)
    }

    @Test fun rejectsNonHttpSchemesWithoutRequesting() = runTest {
        for (url in listOf("file:///etc/passwd", "ftp://img.example.com/p.png", "not a url")) {
            assertNull(fetcher().fetch(url), url)
        }
        assertEquals(emptyList(), requests)
    }

    @Test fun rejectsLocalAndPrivateAddressesWithoutRequesting() = runTest {
        val urls = listOf(
            "http://127.0.0.1/p.png", "http://localhost/p.png", "http://192.168.1.1/p.png", "http://10.1.2.3/p.png",
            "http://169.254.169.254/latest", "http://100.64.0.1/p.png", "http://[::1]/p.png",
            "https://intranet.example.com/p.png", "https://v6.example.com/p.png",
        )
        for (url in urls) assertNull(fetcher().fetch(url), url)
        assertEquals(emptyList(), requests)
    }

    @Test fun redirectIntoPrivateNetworkIsRefused() = runTest {
        assertNull(fetcher().fetch("https://img.example.com/to-private"))
        assertEquals(listOf("https://img.example.com/to-private"), requests)
    }

    @Test fun redirectToPublicHostIsFollowed() = runTest {
        assertContentEquals(png, fetcher().fetch("https://img.example.com/to-public")!!.bytes)
    }

    @Test fun redirectLoopStopsAtCap() = runTest {
        assertNull(fetcher().fetch("https://img.example.com/loop"))
        assertEquals(HeroImageFetcher.MAX_REDIRECTS + 1, requests.size)
    }

    @Test fun oversizedImagesAreDropped() = runTest {
        assertNull(fetcher().fetch("https://img.example.com/big"), "declared length over cap")
        assertNull(fetcher().fetch("https://img.example.com/stream"), "streamed body over cap")
    }

    @Test fun imagesDeclaringTooManyPixelsOrUnknownFormatsAreDropped() = runTest {
        assertNull(fetcher().fetch("https://img.example.com/bomb"))
        assertNull(fetcher().fetch("https://img.example.com/garbage"))
    }
}
