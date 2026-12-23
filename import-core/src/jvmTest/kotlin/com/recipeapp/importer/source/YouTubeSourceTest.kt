package com.recipeapp.importer.source

import com.recipeapp.importer.corpusFile
import com.recipeapp.importer.extract.RuleTextExtractor
import com.recipeapp.importer.model.SourceKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class YouTubeSourceTest {
    @Test fun videoIds() {
        assertEquals("UuDhT3vmtxs", YouTubeSource.videoId("https://youtu.be/UuDhT3vmtxs?is=I6nVWaJrL3-DVttY"))
        assertEquals("b5CJTfzWEWo", YouTubeSource.videoId("https://www.youtube.com/watch?v=b5CJTfzWEWo&t=10"))
        assertEquals("abc123DEF45", YouTubeSource.videoId("https://www.youtube.com/shorts/abc123DEF45"))
        assertNull(YouTubeSource.videoId("https://example.com/watch?v=b5CJTfzWEWo"))
        assertNull(YouTubeSource.videoId("not a url"))
    }

    @Test fun fromMetadataCanonicalisesUrl() {
        val doc = YouTubeSource.fromMetadata("https://youtu.be/UuDhT3vmtxs?is=x", "T", "D")
        assertEquals(SourceKind.YOUTUBE, doc.kind)
        assertEquals("https://www.youtube.com/watch?v=UuDhT3vmtxs", doc.sourceUrl)
        assertEquals("D", doc.plainText)
        assertEquals("T", doc.title)
    }

    @Test fun corpusDescriptionsNeedVideoPath() {
        for (name in listOf("pepin-corn-fritters", "whole-chicken")) {
            val json = Json.parseToJsonElement(corpusFile("youtube/$name.json").decodeToString()).jsonObject
            val doc = YouTubeSource.fromMetadata(
                json["url"]!!.jsonPrimitive.content,
                json["title"]!!.jsonPrimitive.content,
                json["description"]!!.jsonPrimitive.content,
            )
            assertNull(RuleTextExtractor().extract(doc), name)
        }
    }
}
