package com.recipeapp.importer.web

import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.SourceKind
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/** Reads an HTML page into an [ImportDocument] with JSON-LD blocks and block-structured plain text. */
class JsoupHtmlReader {
    fun read(html: String, url: String): ImportDocument {
        val doc = Jsoup.parse(html, url)
        val structured = doc.select("script[type=application/ld+json]").map { it.data() }
        val title = doc.selectFirst("meta[property=og:title]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: doc.title().takeIf { it.isNotBlank() }
        val ogImage = doc.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.isNotBlank() }
        val images = listOfNotNull(ogImage?.let { ImageRef("og-image", guessMime(it), null, it) })

        val main = MAIN_SELECTORS.firstNotNullOfOrNull { doc.selectFirst(it) } ?: doc.body()
        main.select(REMOVED).remove()
        val text = StringBuilder()
        render(main, text)
        val plain = text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

        return ImportDocument(
            kind = SourceKind.WEB,
            sourceUrl = url,
            title = title,
            pages = emptyList(),
            plainText = plain,
            images = images,
            structuredData = structured,
            needsOcr = false,
        )
    }

    private fun render(node: Node, out: StringBuilder) {
        when (node) {
            is TextNode -> out.append(node.wholeText.replace(Regex("\\s+"), " "))
            is Element -> {
                val tag = node.normalName()
                if (tag == "script" || tag == "style") return
                if (tag == "br") { out.append('\n'); return }
                val block = node.isBlock || tag == "li"
                if (block) out.append('\n')
                val heading = tag.length == 2 && tag[0] == 'h' && tag[1] in '1'..'6'
                // An empty heading would otherwise become a bare `#` line.
                if (heading && node.text().isBlank()) return
                if (heading) out.append("# ")
                node.childNodes().forEach { render(it, out) }
                if (block) out.append('\n')
            }
        }
    }

    private fun guessMime(url: String): String {
        val ext = url.substringBefore('?').substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/*"
        }
    }

    private companion object {
        val MAIN_SELECTORS = listOf("article", ".post-body", "main", "[itemprop=articleBody]")
        const val REMOVED = "script, style, nav, footer, header, aside, form, .comments, #comments"
    }
}
