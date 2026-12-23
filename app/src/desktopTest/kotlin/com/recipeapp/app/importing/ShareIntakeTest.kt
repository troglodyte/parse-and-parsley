package com.recipeapp.app.importing

import com.recipeapp.core.importing.ImportSource
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShareIntakeTest {
    private val pkg = "com.recipeapp.androidapp"
    private fun ok(scheme: String?, authority: String?, own: Set<String> = emptySet()) =
        ShareIntake.isAcceptableUri(scheme, authority, pkg, own)

    @Test fun onlyForeignContentUrisPass() {
        assertTrue(ok("content", "com.android.providers.downloads.documents"))
        assertTrue(ok("CONTENT", "media"))
        for (scheme in listOf("file", "http", "https", "android.resource", "ftp", "", null)) assertFalse(ok(scheme, "media"), "$scheme")
        assertFalse(ok("content", null))
        assertFalse(ok("content", ""))
    }

    @Test fun ownAuthoritiesAreRefused() {
        assertFalse(ok("content", pkg))
        assertFalse(ok("content", "$pkg.fileprovider"))
        assertFalse(ok("content", "COM.RECIPEAPP.ANDROIDAPP.FILEPROVIDER"))
        assertFalse(ok("content", "other.provider", setOf("other.provider")))
    }

    @Test fun userInfoInTheAuthorityIsRefused() {
        // Android reads "0@authority" as user 0 + authority, which would reach our own provider.
        assertFalse(ok("content", "0@$pkg.fileprovider"))
        assertFalse(ok("content", "x@other.provider"))
        assertFalse(ok("content", "@other.provider"))
    }

    @Test fun kindComesFromTheBytes() {
        assertEquals(ShareIntake.Kind.PDF, ShareIntake.sniff("%PDF-1.7 ...".encodeToByteArray()))
        assertEquals(ShareIntake.Kind.ZIP, ShareIntake.sniff(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1)))
        assertEquals(ShareIntake.Kind.TEXT, ShareIntake.sniff("# Pancakes".encodeToByteArray()))
        assertEquals(ShareIntake.Kind.TEXT, ShareIntake.sniff(ByteArray(0)))
        assertEquals(ShareIntake.Kind.TEXT, ShareIntake.sniff("%PD".encodeToByteArray()))
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertEquals(ShareIntake.Kind.IMAGE, ShareIntake.sniff(png))
        assertEquals(ShareIntake.Kind.IMAGE, ShareIntake.sniff(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertEquals(ShareIntake.Kind.TEXT, ShareIntake.sniff("GIF89a".encodeToByteArray()), "gif isn't an accepted import image")
        assertIs<ImportSource.Images>(PickedFile("x.txt", png).sniffedImportSource())
        // a PDF named .md and declared text/markdown is still a PDF
        assertIs<ImportSource.PdfBytes>(PickedFile("recipe.md", "%PDF-1.4".encodeToByteArray()).sniffedImportSource())
        assertIs<ImportSource.MarkdownFile>(PickedFile("recipe.pdf", "# hi".encodeToByteArray()).sniffedImportSource())
    }

    @Test fun boundedReadStopsAtTheCap() {
        fun source(total: Int): (ByteArray) -> Int {
            var left = total
            return { buf -> if (left == 0) -1 else minOf(left, buf.size).also { left -= it } }
        }
        assertEquals(100, ShareIntake.readBounded(100, source(100))!!.size)
        assertNull(ShareIntake.readBounded(100, source(101)))
        assertEquals(200_000, ShareIntake.readBounded(200_000, source(200_000))!!.size)
        assertNull(ShareIntake.readBounded(200_000, source(200_001)))
        assertContentEquals(ByteArray(0), ShareIntake.readBounded(10) { -1 })
        // an endless stream is refused, not buffered
        assertNull(ShareIntake.readBounded(1000) { buf -> buf.size })
    }
}
