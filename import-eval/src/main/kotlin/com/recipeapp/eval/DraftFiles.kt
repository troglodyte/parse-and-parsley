package com.recipeapp.eval

import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.readingOrderText
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The file hand-off for AI that runs elsewhere (Gemini Nano on the phone): export the text each sample gives an AI
 * provider, then score the drafts that come back as `<id>.json`.
 */
object DraftFiles {
    private val json = Json { ignoreUnknownKeys = true }

    /** Samples a text-only provider can take: everything but YouTube. */
    fun textEntries(corpus: Corpus): List<ManifestEntry> = corpus.entries().filter { it.kind != SourceKind.YOUTUBE }

    /** The same text the cloud path sends ([Corpus.document] → plainText or PDF reading order). */
    fun inputText(corpus: Corpus, entry: ManifestEntry): String =
        corpus.document(entry).let { it.plainText ?: it.readingOrderText() }

    /** Writes `<dir>/<id>.txt` per text sample; returns the files written. */
    fun export(corpus: Corpus, dir: File): List<File> {
        dir.mkdirs()
        return textEntries(corpus).map { e -> File(dir, "${e.id}.txt").also { it.writeText(inputText(corpus, e)) } }
    }

    class Scored(val entry: ManifestEntry, val draft: RecipeDraft?, val score: SampleScore?)

    /** One row per text sample; a sample whose draft file is missing scores as all-missing. */
    fun score(corpus: Corpus, dir: File): List<Scored> = textEntries(corpus).map { e ->
        val expected = corpus.expected(e)
        val file = File(dir, "${e.id}.json")
        val draft = if (file.isFile) json.decodeFromString(RecipeDraft.serializer(), file.readText()) else null
        val score = expected?.let { if (draft != null) Scorer.score(it, draft) else Scorer.scoreMissing(it) }
        Scored(e, draft, score)
    }

    fun report(rows: List<Scored>, label: String): String = buildString {
        appendLine("$label")
        appendLine("id | ingredients m/e (+extra) | steps m/e | verifiedByUser")
        for (r in rows) {
            val body = when {
                r.draft == null -> "NO DRAFT" + (r.score?.let { " (expected ${it.ingredientsExpected} ingredients, ${it.stepsExpected} steps)" } ?: "")
                r.score == null -> "no expected yet"
                else -> "ing ${r.score.ingredientsMatched}/${r.score.ingredientsExpected} (+${r.score.extraIngredients}) | steps ${r.score.stepsMatched}/${r.score.stepsExpected}" +
                    if (r.score.titleOk) "" else " | TITLE MISMATCH"
            }
            appendLine("${r.entry.id} | $body | verified=${r.entry.verifiedByUser}")
        }
        val verified = rows.filter { it.entry.verifiedByUser }.mapNotNull { it.score }
        append("TOTAL (verified only): ${verified.size} samples | ${Totals.of(verified).format()}")
    }
}
