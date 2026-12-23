package com.recipeapp.eval

import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.pdf.PdfBoxReader
import com.recipeapp.importer.source.YouTubeSource
import com.recipeapp.importer.web.JsoupHtmlReader
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/** One entry of `corpus/sources/manifest.json`; [expected] is null until a human has written it (YouTube). */
@Serializable
data class ManifestEntry(
    val id: String,
    val source: String,
    val kind: SourceKind,
    val expected: String?,
    val verifiedByUser: Boolean,
    val knownRuleGap: String? = null,
    val reviewNotes: List<String> = emptyList(),
)

/** Reads the manifest, expected drafts and sources from a corpus directory. */
class Corpus(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true }

    fun entries(): List<ManifestEntry> =
        json.decodeFromString(
            File(dir, MANIFEST).also { check(it.isFile) { "corpus sources missing: see corpus/README.md" } }.readText(),
        )

    fun expected(entry: ManifestEntry): RecipeDraft? =
        entry.expected?.let { json.decodeFromString<RecipeDraft>(File(dir, it).readText()) }

    fun sourceFile(entry: ManifestEntry): File = File(dir, entry.source)

    fun document(entry: ManifestEntry): ImportDocument {
        val file = sourceFile(entry)
        check(file.isFile) { "corpus sources missing: see corpus/README.md" }
        return when (entry.kind) {
            SourceKind.PDF -> PdfBoxReader().read(file.readBytes())
            SourceKind.WEB -> JsoupHtmlReader().read(file.readText(), "https://example.test/${entry.id}")
            SourceKind.YOUTUBE -> {
                val meta = json.parseToJsonElement(file.readText()).jsonObject
                YouTubeSource.fromMetadata(
                    meta.getValue("url").jsonPrimitive.content,
                    meta.getValue("title").jsonPrimitive.content,
                    meta.getValue("description").jsonPrimitive.content,
                )
            }
            else -> error("unsupported corpus kind ${entry.kind}")
        }
    }

    companion object {
        /** The samples are third-party recipes, so the manifest lives with them in the git-ignored `sources/`. */
        const val MANIFEST = "sources/manifest.json"
    }
}
