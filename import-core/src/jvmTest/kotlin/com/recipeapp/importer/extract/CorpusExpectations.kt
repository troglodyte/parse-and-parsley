package com.recipeapp.importer.extract

import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.io.File

/** One entry of `corpus/sources/manifest.json`. */
@Serializable
data class ManifestEntry(
    val id: String,
    val source: String,
    val kind: SourceKind,
    val expected: String?,
    val verifiedByUser: Boolean,
    val knownRuleGap: String? = null,
) {
    override fun toString() = id
}

/** Manifest, expected drafts and the normalisation the corpus tests compare with. */
object CorpusExpectations {
    private val json = Json { ignoreUnknownKeys = true }
    private val corpusDir = File(System.getProperty("corpus.dir"))

    /** Skips the test when the private samples are not there. */
    fun entries(kind: SourceKind): List<ManifestEntry> {
        val manifest = File(corpusDir, "sources/manifest.json")
        assumeTrue(manifest.isFile, "corpus sources missing: see corpus/README.md")
        return json.decodeFromString<List<ManifestEntry>>(manifest.readText())
            .filter { it.kind == kind && it.expected != null }
    }

    fun expectedDraft(entry: ManifestEntry): RecipeDraft =
        json.decodeFromString(File(corpusDir, checkNotNull(entry.expected)).readText())

    /** Group names with whitespace-normalised raw ingredient lines. */
    fun groups(d: RecipeDraft) = d.ingredientGroups.map { g -> g.name to g.items.map { normalise(it.raw) } }

    /** Collapses runs of whitespace (including no-break spaces) and trims. */
    fun normalise(s: String) = s.replace('\u00A0', ' ').trim().replace(Regex("\\s+"), " ")
}
