package com.recipeapp.core.shopping

/** One row of the list: what it says, and the stored [lines] behind it. */
data class ListEntry(
    val name: String,
    val amount: String?,
    val recipeTitle: String?,
    val nameKey: String,
    val category: StoreCategory,
    val lines: List<ShoppingLine>,
)

data class ListSection(val title: String, val additionId: String?, val entries: List<ListEntry>)

data class ShoppingView(val sections: List<ListSection>, val done: List<ListEntry>)

private const val ADDED_BY_HAND = "Added by hand"

/** Like lines merged, under category headings. Ticked and unticked lines never share an entry. */
fun combinedView(lines: List<ShoppingLine>, overrides: Map<String, String>): ShoppingView {
    val (done, open) = lines.partition { it.checked }
    val sections = mergedEntries(open, overrides).groupBy { it.category }
        .entries.sortedBy { it.key }
        .map { (category, entries) -> ListSection(category.label, null, entries) }
    return ShoppingView(sections, mergedEntries(done, overrides).sortedBy { it.category })
}

/** The lines as written, one section per added recipe, then the ones typed by hand. */
fun byRecipeView(lines: List<ShoppingLine>, overrides: Map<String, String>): ShoppingView {
    val additions = lines.groupBy { it.additionId }.entries.sortedBy { it.key == null }
    val sections = additions.mapNotNull { (additionId, added) ->
        val entries = added.filterNot { it.checked }.map { rawEntry(it, overrides, recipeTitle = null) }
        // A recipe stays while any of its lines does, so it can still be removed.
        if (additionId == null && entries.isEmpty()) return@mapNotNull null
        val title = if (additionId == null) ADDED_BY_HAND else added.first().recipeTitle.orEmpty()
        ListSection(title, additionId, entries)
    }
    val done = lines.filter { it.checked }.map { rawEntry(it, overrides, it.recipeTitle) }
    return ShoppingView(sections, done)
}

private data class MergeKey(val nameKey: String, val size: String?, val lineId: String?)

private fun mergedEntries(lines: List<ShoppingLine>, overrides: Map<String, String>): List<ListEntry> =
    lines.map { it to cleanLine(it.raw) }
        // An unclear line keys on its own id, so it merges with nothing.
        .groupBy { (line, clean) -> MergeKey(clean.nameKey, clean.size, line.id.takeUnless { clean.understood }) }
        .values.map { same -> mergedEntry(same, overrides) }
        .sortedWith(compareBy<ListEntry> { it.nameKey.substringAfterLast(' ') }.thenBy { it.nameKey })

private fun mergedEntry(same: List<Pair<ShoppingLine, CleanLine>>, overrides: Map<String, String>): ListEntry {
    val first = same.first().second
    val amounts = same.mapNotNull { (_, clean) -> clean.min?.let { Amount(it, clean.max, clean.unit) } }
    return ListEntry(
        name = first.size?.let { "${first.name} ($it)" } ?: first.name,
        amount = formatAmounts(addAmounts(amounts), plusSome = amounts.size < same.size),
        recipeTitle = null,
        nameKey = first.nameKey,
        category = category(first, overrides),
        lines = same.map { it.first },
    )
}

private fun rawEntry(line: ShoppingLine, overrides: Map<String, String>, recipeTitle: String?): ListEntry {
    val clean = cleanLine(line.raw)
    return ListEntry(line.raw, null, recipeTitle, clean.nameKey, category(clean, overrides), listOf(line))
}

private fun category(clean: CleanLine, overrides: Map<String, String>): StoreCategory =
    StoreCategory.entries.firstOrNull { it.name == overrides[clean.nameKey] } ?: guessCategory(clean)
