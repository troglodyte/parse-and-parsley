package com.recipeapp.core.markdown

import com.recipeapp.core.files.ImageHeader
import com.recipeapp.core.model.CookedEvent
import com.recipeapp.core.model.Recipe
import com.recipeapp.core.model.toRecipe
import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.ImageRef
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft
import com.recipeapp.importer.model.SourceKind
import com.recipeapp.importer.model.IngredientGroup as DraftGroup

/** What a draft lacks: the user's own data that a Markdown file carries. */
data class RecipeDetails(
    val attribution: String?,
    val prepTime: String?,
    val cookTime: String?,
    val tags: List<String>,
    val rating: Int,
    val archived: Boolean,
    val cooked: List<CookedEntry>,
)

data class CookedEntry(val cookedAt: Long, val note: String?)

/** Result of reading Markdown. The draft has `Provenance.MARKDOWN` and ingredients re-parsed from their raw text. */
data class ImportedMarkdown(val draft: RecipeDraft, val details: RecipeDetails)

/** A new unsaved [Recipe] from the imported file; [newId] makes ids for cooked events. */
fun ImportedMarkdown.toRecipe(id: String, sourceKind: SourceKind, now: Long, newId: () -> String): Recipe =
    draft.toRecipe(id, sourceKind, now).copy(
        attribution = details.attribution,
        prepTime = details.prepTime,
        cookTime = details.cookTime,
        tags = details.tags,
        rating = details.rating,
        archived = details.archived,
        cooked = details.cooked.map { CookedEvent(newId(), it.cookedAt, it.note) },
    )

/**
 * Our Markdown format (spec §6.6).
 *
 * Ingredient lines are written from `raw` only. On import the parsed fields come from
 * [IngredientLineParser], so a re-import equals the original only up to that re-parse: values the user
 * edited by hand in the parsed fields, and ingredient categories, are not kept. Text is trimmed, and a
 * newline inside an ingredient line becomes a space.
 */
object MarkdownCodec {
    private const val CONTINUATION = "    "

    /** The bundle path of the hero image: `images/<recipe id>.<ext>`; null if the recipe has none. */
    fun imagePath(recipe: Recipe): String? {
        val hero = recipe.heroImage ?: return null
        val ext = hero.substringAfterLast('.', "jpg").lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "jpg" }
        return "images/${recipe.id.replace(Regex("[^A-Za-z0-9._-]"), "_")}.$ext"
    }

    fun export(recipe: Recipe, withImage: Boolean): String {
        val fm = buildList {
            add("title" to FrontMatter.scalar(recipe.title))
            recipe.sourceUrl?.let { add("source" to FrontMatter.scalar(it)) }
            recipe.attribution?.let { add("attribution" to FrontMatter.scalar(it)) }
            recipe.yield?.let { add("yield" to FrontMatter.scalar(it)) }
            recipe.prepTime?.let { add("prepTime" to FrontMatter.scalar(it)) }
            recipe.cookTime?.let { add("cookTime" to FrontMatter.scalar(it)) }
            recipe.totalTime?.let { add("totalTime" to FrontMatter.scalar(it)) }
            if (recipe.tags.isNotEmpty()) add("tags" to FrontMatter.list(recipe.tags))
            if (recipe.rating > 0) add("rating" to recipe.rating.toString())
            if (recipe.archived) add("archived" to "true")
            if (recipe.cooked.isNotEmpty()) {
                add("cooked" to FrontMatter.list(recipe.cooked.map { Iso8601.format(it.cookedAt) + (it.note?.let { n -> " | $n" } ?: "") }))
            }
        }
        val out = StringBuilder(FrontMatter.write(fm))
        out.append("\n# ").append(recipe.title.replace('\n', ' ').trim()).append("\n")
        imagePath(recipe)?.takeIf { withImage }?.let { out.append("\n![](").append(it).append(")\n") }
        recipe.description?.trim()?.takeIf { it.isNotEmpty() }?.let { out.append("\n").append(escapeBlock(it)).append("\n") }
        if (recipe.ingredientGroups.any { it.name != null || it.ingredients.isNotEmpty() }) {
            out.append("\n## Ingredients\n")
            recipe.ingredientGroups.forEachIndexed { i, g ->
                if (i > 0 || g.name != null) out.append("\n###").append(g.name?.let { " " + it.replace('\n', ' ').trim() } ?: "").append("\n")
                if (g.ingredients.isNotEmpty()) out.append("\n")
                g.ingredients.forEach { out.append("- ").append(escapeLine(it.raw.replace('\n', ' ').trim(), listItem = true)).append("\n") }
            }
        }
        if (recipe.steps.isNotEmpty()) {
            out.append("\n## Instructions\n\n")
            recipe.steps.forEachIndexed { i, s ->
                val lines = s.trim().lines()
                out.append(i + 1).append(". ").append(escapeLine(lines.first(), listItem = true)).append("\n")
                lines.drop(1).forEach { out.append(if (it.isBlank()) "" else CONTINUATION + it).append("\n") }
            }
        }
        recipe.notes.trim().takeIf { it.isNotEmpty() }?.let { out.append("\n## Notes\n\n").append(escapeBlock(it)).append("\n") }
        return out.toString()
    }

    /** [images] maps a path as written in the file (`images/x.jpg`) to its bytes. Tolerant of hand-written variations. */
    fun import(text: String, images: Map<String, ByteArray> = emptyMap()): ImportedMarkdown {
        val (fm, body) = FrontMatter.split(text.replace("\r\n", "\n").replace('\r', '\n'))
        val sections = splitSections(body)

        var h1: String? = null
        var imageLink: String? = null
        val description = ArrayList<String>()
        for (line in sections.preamble) {
            if (description.isEmpty()) {
                if (line.isBlank()) continue
                if (h1 == null && line.startsWith("# ")) { h1 = line.removePrefix("# ").trim(); continue }
                if (imageLink == null) {
                    val m = imageRegex.matchEntire(line.trim())
                    if (m != null) { imageLink = m.groupValues[1]; continue }
                }
            }
            description += line
        }
        val title = fm["title"]?.let(FrontMatter::parseScalar)?.takeIf { it.isNotBlank() } ?: h1 ?: "Untitled"
        fun scalar(key: String) = fm[key]?.let(FrontMatter::parseScalar)?.takeIf { it.isNotEmpty() }

        val hero = imageLink?.let { link ->
            val bytes = images[link] ?: images[link.removePrefix("./")]
            bytes?.takeIf(ImageHeader::isSafe)?.let { ImageRef(link.substringAfterLast('/').substringBeforeLast('.'), mimeFor(link), it, null) }
        }
        val notes = unescapeBlock(sections.notes.joinToString("\n")).trim()
        val draft = RecipeDraft(
            title = title,
            yield = scalar("yield"),
            totalTime = scalar("totaltime"),
            description = unescapeBlock(description.joinToString("\n")).trim().ifEmpty { null },
            ingredientGroups = parseIngredients(sections.ingredients),
            steps = parseSteps(sections.steps),
            notes = if (notes.isEmpty()) emptyList() else listOf(notes),
            sourceUrl = scalar("source") ?: scalar("sourceurl"),
            heroImage = hero,
            provenance = Provenance.MARKDOWN,
        )
        val details = RecipeDetails(
            attribution = scalar("attribution"),
            prepTime = scalar("preptime"),
            cookTime = scalar("cooktime"),
            tags = fm["tags"]?.let(FrontMatter::parseList).orEmpty(),
            rating = (scalar("rating")?.toIntOrNull() ?: 0).coerceIn(0, 5),
            archived = scalar("archived")?.lowercase() == "true",
            cooked = fm["cooked"]?.let(FrontMatter::parseList).orEmpty().mapNotNull(::parseCooked),
        )
        return ImportedMarkdown(draft, details)
    }

    private val imageRegex = Regex("""^!\[[^\]]*]\(([^)]+)\)$""")
    private val markerRegex = Regex("""^ {0,3}(?:\d+[.)]|[-*+])\s+(.*)$""")

    private fun mimeFor(path: String) = when (path.substringAfterLast('.').lowercase()) {
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        else -> "image/jpeg"
    }

    private fun parseCooked(item: String): CookedEntry? {
        val date = item.substringBefore(" | ")
        val at = Iso8601.parse(date) ?: return null
        return CookedEntry(at, if (" | " in item) item.substringAfter(" | ") else null)
    }

    private class Sections(
        val preamble: List<String>,
        val ingredients: List<String>,
        val steps: List<String>,
        val notes: List<String>,
    )

    private fun splitSections(body: String): Sections {
        val pre = ArrayList<String>()
        val ing = ArrayList<String>()
        val steps = ArrayList<String>()
        val notes = ArrayList<String>()
        var current: MutableList<String>? = pre
        for (line in body.lines()) {
            if (line.startsWith("## ") || line == "##") {
                val h = line.removePrefix("##").trim().lowercase()
                current = when {
                    h.startsWith("ingredient") -> ing
                    h.startsWith("instruction") || h.startsWith("direction") || h.startsWith("method") || h.startsWith("step") -> steps
                    h.startsWith("note") -> notes
                    else -> null
                }
            } else {
                current?.add(line)
            }
        }
        return Sections(pre, ing, steps, notes)
    }

    private fun parseIngredients(lines: List<String>): List<DraftGroup> {
        val groups = ArrayList<DraftGroup>()
        var name: String? = null
        var items = ArrayList<com.recipeapp.importer.model.Ingredient>()
        var open = false
        fun flush() {
            if (open && (name != null || items.isNotEmpty())) groups += DraftGroup(name, items)
            items = ArrayList()
        }
        for (line in lines) {
            if (line.isBlank()) continue
            if (line.startsWith("#")) {
                flush()
                name = line.trimStart('#').trim().ifEmpty { null }
                open = true
                continue
            }
            open = true
            val content = markerRegex.matchEntire(line)?.groupValues?.get(1) ?: line.trim()
            val raw = unescapeLine(content.trim(), listItem = true)
            if (raw.isNotEmpty()) items += IngredientLineParser.parse(raw)
        }
        flush()
        return groups
    }

    private fun parseSteps(lines: List<String>): List<String> {
        val steps = ArrayList<StringBuilder>()
        var pendingBlank = 0
        for (line in lines) {
            when {
                line.isBlank() -> pendingBlank++
                line.startsWith(CONTINUATION) && steps.isNotEmpty() -> {
                    steps.last().append("\n".repeat(pendingBlank + 1)).append(line.removePrefix(CONTINUATION))
                    pendingBlank = 0
                }
                else -> {
                    pendingBlank = 0
                    val content = markerRegex.matchEntire(line)?.groupValues?.get(1) ?: line.trim()
                    if (content.isNotBlank()) steps += StringBuilder(unescapeLine(content.trim(), listItem = true))
                }
            }
        }
        return steps.map { it.toString().trim() }
    }
}
