package com.recipeapp.app.detail

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WebLinkTest {
    @Test fun acceptsHttpAndHttps() {
        assertEquals("https://example.com/r", openableWebUrl("https://example.com/r"))
        assertEquals("HTTP://Example.com", openableWebUrl("  HTTP://Example.com "))
    }

    @Test fun rejectsOtherSchemesAndJunk() {
        listOf(
            "file:///etc/passwd",
            "javascript:alert(1)",
            "intent://x#Intent;end",
            "content://com.x/y",
            "ftp://example.com",
            "https://",
            "https:///path",
            "https://exa mple.com",
            "https://example.com/\nx",
            "example.com",
            "",
        ).forEach { assertNull(openableWebUrl(it), it) }
    }
}
