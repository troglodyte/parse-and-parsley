package com.recipeapp.importer.extract

import com.recipeapp.importer.ingredient.IngredientLineParser
import com.recipeapp.importer.model.ImportDocument
import com.recipeapp.importer.model.IngredientGroup
import com.recipeapp.importer.model.Provenance
import com.recipeapp.importer.model.RecipeDraft

/**
 * Flowing text (web page body, pasted text, single-column PDF): walks [ImportDocument.plainText], or for a PDF its
 * [flowingText], line by line.
 * Section headings (`Ingredients`, `Method`, `Notes`, …) switch what each following line becomes;
 * text with no section headings at all opens sections at the first ingredient-like or numbered line.
 * Lines outside any section that are neither the title nor a yield above the first section are returned as leftovers.
 */
class RuleTextExtractor : Extractor {

    override fun extract(doc: ImportDocument): RecipeDraft? = extractWithLeftovers(doc)?.first

    override fun extractWithLeftovers(doc: ImportDocument): Pair<RecipeDraft, List<String>>? {
        val lines = (doc.plainText ?: doc.flowingText()).lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.count { IngredientLineParser.looksLikeIngredient(stripBullet(it)) } < 2) return null
        val headed = lines.any { sectionHeading(it.trimStart('#').trim()) != null }
        val walk = Walk(doc.title?.trim()?.ifEmpty { null }, implicitSections = !headed)
        lines.forEachIndexed { index, line -> walk.read(line, isFirst = index == 0) }
        return walk.draft(doc) to walk.leftovers
    }

    internal object Headings {
        /** Whether [text] is a heading such as `Ingredients` or `Method`. */
        fun isSection(text: String) = sectionHeading(text) != null
    }

    private enum class Section { INGREDIENTS, STEPS, NOTES }

    private class Group(val name: String?) {
        val items = mutableListOf<String>()
    }

    /** Mutable state of one pass over the lines. */
    private class Walk(private val documentTitle: String?, private val implicitSections: Boolean) {
        var title: String? = null
        var yield: String? = null
        val groups = mutableListOf<Group>()
        val steps = mutableListOf<String>()
        val notes = mutableListOf<String>()
        val leftovers = mutableListOf<String>()

        private var section: Section? = null
        private var sawSection = false

        /** Whether the current steps/notes section is a bulleted list; null before its first item. */
        private var bulleted: Boolean? = null

        /** A note inside the ingredient list ends the current group. */
        private var afterNote = false

        fun read(line: String, isFirst: Boolean) {
            val isHeading = line.startsWith("#")
            val headingText = line.trimStart('#').trim()
            // A bare `#` (empty HTML heading) carries no text: it is neither a title nor a group.
            if (isHeading && headingText.isEmpty()) return

            sectionHeading(headingText)?.let { (s, ingredientsFor) ->
                section = s
                sawSection = true
                bulleted = null
                afterNote = false
                if (ingredientsFor != null && yield == null) yield = ingredientsFor
                return
            }
            if (title == null && !sawSection) {
                if (isHeading) { title = headingText; return }
                if (isFirst && documentTitle == null && isShortTitle(line)) { title = line; return }
            }
            if (isHeading) {
                if (section == Section.INGREDIENTS && isGroupHeading(headingText)) startGroup(headingText)
                else { section = null; leftovers += line }
                return
            }

            val text = stripBullet(line)
            if (!sawSection && section == null && yield == null && isYieldLine(text)) { yield = text; return }
            if (section == null) {
                // Without any section heading, an ingredient-like or numbered line opens its section;
                // with headings, such lines outside a section are page furniture ("8 Mar").
                if (!implicitSections) { leftovers += line; return }
                section = when {
                    IngredientLineParser.looksLikeIngredient(text) -> Section.INGREDIENTS
                    NUMBERED_STEP.containsMatchIn(text) -> Section.STEPS
                    else -> { leftovers += line; return }
                }
            } else if (section == Section.INGREDIENTS && NUMBERED_STEP.containsMatchIn(text)) {
                // Numbered steps straight after an unheaded ingredient list.
                section = Section.STEPS
                bulleted = null
            }
            when (section) {
                Section.INGREDIENTS -> readIngredientLine(text)
                Section.STEPS, Section.NOTES -> {
                    val isBullet = text != line
                    if (bulleted == true && !isBullet) { section = null; leftovers += line; return }
                    if (bulleted == null) bulleted = isBullet
                    if (section == Section.NOTES) notes += text
                    else STEP_NUMBER.replaceFirst(text, "").ifEmpty { null }?.let { steps += it }
                }
                null -> Unit
            }
        }

        private fun readIngredientLine(text: String) {
            when {
                isGroupHeading(text) -> startGroup(text)
                YIELD.containsMatchIn(text) && yield == null -> yield = text
                IngredientLineParser.looksLikeIngredient(text) -> addIngredient(text)
                FOOTNOTE.containsMatchIn(text) || isSentence(text) -> { notes += text; afterNote = true }
                // A quantity-less line ("Salt and pepper to taste") continues the list, unless a note interrupted it.
                afterNote -> notes += text
                else -> addIngredient(text)
            }
        }

        private fun startGroup(heading: String) {
            groups += Group(heading.removeSuffix(":").trim())
            afterNote = false
        }

        private fun addIngredient(text: String) {
            if (groups.isEmpty() || afterNote) groups += Group(null)
            groups.last().items += text
            afterNote = false
        }

        fun draft(doc: ImportDocument): RecipeDraft {
            // A group heading with no items under it is unexplained text, not a group.
            groups.filter { it.items.isEmpty() }.forEach { g -> g.name?.let { leftovers += it } }
            return RecipeDraft(
                title = title ?: documentTitle ?: "",
                yield = yield,
                totalTime = null,
                description = null,
                ingredientGroups = groups.filter { it.items.isNotEmpty() }
                    .map { g -> IngredientGroup(g.name, g.items.map(IngredientLineParser::parse)) },
                steps = steps,
                notes = notes,
                sourceUrl = doc.sourceUrl,
                heroImage = doc.images.firstOrNull(),
                provenance = Provenance.TEXT_RULES,
            )
        }
    }

    private companion object {
        val INGREDIENTS_HEADING = Regex("^ingredients(?:\\s+for\\s+(.+?))?:?$", RegexOption.IGNORE_CASE)
        val STEPS_HEADING = Regex("^(?:instructions|directions|method|preparation):?$", RegexOption.IGNORE_CASE)
        val NOTES_HEADING = Regex("^(?:notes?|tips?|mise en place):?$", RegexOption.IGNORE_CASE)
        val FOR_THE = Regex("^for the\\s", RegexOption.IGNORE_CASE)
        val YIELD = Regex("^(?:serves|makes|yields?:?)\\s", RegexOption.IGNORE_CASE)
        val COUNT = Regex("\\d|\\b(?:one|two|three|four|five|six|eight|ten|twelve|dozen)\\b", RegexOption.IGNORE_CASE)
        val FOOTNOTE = Regex("^(?:\\*|(?:please\\s+)?notes?:)", RegexOption.IGNORE_CASE)
        val BULLET = Regex("^[·•-][\\s\\u00A0]+")
        val NUMBERED_STEP = Regex("^(?:step\\s*\\d+|\\d+[.)])\\s", RegexOption.IGNORE_CASE)
        val STEP_NUMBER = Regex("^(?:step\\s*\\d+\\s*[.):-]?|\\d+[.)])\\s*", RegexOption.IGNORE_CASE)

        /** The section a heading line opens, with the `Ingredients for …` tail as a yield. */
        fun sectionHeading(text: String): Pair<Section, String?>? {
            INGREDIENTS_HEADING.matchEntire(text)?.let { m ->
                return Section.INGREDIENTS to m.groupValues[1].ifEmpty { null }
            }
            if (STEPS_HEADING.matches(text)) return Section.STEPS to null
            if (NOTES_HEADING.matches(text)) return Section.NOTES to null
            return null
        }

        /** `For the …`, or a short ALL-CAPS line such as `FILLING`. */
        fun isGroupHeading(text: String): Boolean {
            if (FOR_THE.containsMatchIn(text)) return true
            val letters = text.filter { it.isLetter() }
            return text.firstOrNull()?.isLetter() == true && letters.all { it.isUpperCase() } && wordCount(text) <= 4
        }

        /** A yield above the first section: short and with a number, unlike prose ("Makes a great weeknight dinner"). */
        fun isYieldLine(text: String) = YIELD.containsMatchIn(text) && wordCount(text) <= 8 && COUNT.containsMatchIn(text)

        fun isShortTitle(line: String) = !line.endsWith(".") && wordCount(line) <= 12

        fun isSentence(text: String) = text.endsWith(".") && wordCount(text) >= 8

        fun wordCount(text: String) = text.split(Regex("\\s+")).size

        fun stripBullet(line: String) = BULLET.replaceFirst(line, "")
    }
}
