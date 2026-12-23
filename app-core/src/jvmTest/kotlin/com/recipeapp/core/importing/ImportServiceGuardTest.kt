package com.recipeapp.core.importing

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** A link from a share or paste is untrusted: private addresses are refused up front and on every redirect. */
class ImportServiceGuardTest {
    private val requests = mutableListOf<String>()
    private val page = "<html><head><title>x</title></head><body><h1>Pancakes</h1><p>2 cups flour</p></body></html>"
    private val dns = mapOf("intranet.example.com" to "10.0.0.5")

    private fun service() = ImportService(
        HttpClient(MockEngine { req ->
            requests += req.url.toString()
            when (req.url.host) {
                "bouncer.example.com" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "http://127.0.0.1/admin"))
                "loop.example.com" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://loop.example.com/"))
                else -> respond(page, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html"))
            }
        }),
        object : KeyVault {
            override fun apiKey(): String? = null
            override fun save(key: String) = error("unused")
            override fun clear() = error("unused")
        },
        onDevice = null, pdf = PdfReader { error("no pdf") }, cloudConsent = { false },
        resolveHost = { host -> listOf(InetAddress.getByName(dns[host] ?: if (host[0].isDigit()) host else "93.184.216.34")) },
    )

    @Test fun privateHostIsNotRequested() = runTest {
        for (url in listOf("http://intranet.example.com/p", "http://192.168.1.1/", "http://localhost/", "file:///etc/passwd", "ftp://a.example.com/")) {
            assertIs<ImportOutcome.Unreadable>(service().import(ImportSource.Url(url)), url)
        }
        assertEquals(emptyList(), requests)
    }

    @Test fun redirectToLoopbackIsRefused() = runTest {
        val out = service().import(ImportSource.Url("https://bouncer.example.com/p"))
        assertIs<ImportOutcome.Unreadable>(out)
        assertEquals(listOf("https://bouncer.example.com/p"), requests) // 127.0.0.1 never requested
    }

    @Test fun redirectLoopStops() = runTest {
        assertIs<ImportOutcome.Unreadable>(service().import(ImportSource.Url("https://loop.example.com/")))
        assertTrue(requests.size <= 4)
    }

    @Test fun publicPageIsRead() = runTest {
        val out = service().import(ImportSource.Url("https://recipes.example.com/p"))
        assertIs<ImportOutcome.Extracted>(out)
        assertEquals(listOf("https://recipes.example.com/p"), requests)
    }
}
