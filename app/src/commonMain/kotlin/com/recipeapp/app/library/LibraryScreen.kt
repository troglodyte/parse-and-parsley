package com.recipeapp.app.library

import com.recipeapp.app.ui.fieldColors
import com.recipeapp.app.ui.fieldBackground
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.recipeapp.app.AppGraph
import com.recipeapp.app.ui.AppIcons
import com.recipeapp.app.ui.IconAction
import com.recipeapp.app.ui.ScreenHeader
import com.recipeapp.app.ui.StoredImage
import com.recipeapp.core.files.ImageStore
import com.recipeapp.core.model.LibraryFilter
import com.recipeapp.core.model.RecipeSummary
import com.recipeapp.importer.model.SourceKind
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    graph: AppGraph, state: LibraryState, onOpen: (String) -> Unit, onImport: () -> Unit,
    /** Shown under the header, for what waits on the user. */
    banner: @Composable () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val recipes by state.recipes.collectAsState()
    val filter by state.filter.collectAsState()
    val layout by state.layout.collectAsState()
    val tags by state.availableTags.collectAsState()
    val hasArchived by state.hasArchived.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    var searchOpened by rememberSaveable { mutableStateOf(false) }
    // Set by a tap on the search icon only, so that returning to the screen doesn't bring the keyboard up.
    var focusWanted by remember { mutableStateOf(false) }
    val searchShown = searchOpened || filter.query.isNotEmpty()
    val searchFocus = remember { FocusRequester() }
    val narrowed = filter.copy(query = filter.query.trim()) != LibraryFilter()

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScreenHeader("Recipes") {
            IconAction(AppIcons.Search, "Search", {
                if (searchShown) searchFocus.requestFocus() else { searchOpened = true; focusWanted = true }
            })
            IconAction(AppIcons.Add, "Add a recipe", onImport)
            OverflowMenu(state, layout, graph) { run -> scope.launch { message = run() } }
        }
        banner()
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (searchShown) {
            OutlinedTextField(
                filter.query, state::setQuery, label = { Text("Search") }, singleLine = true,
                trailingIcon = { IconAction(AppIcons.Close, "Close search", { searchOpened = false; state.setQuery("") }) },
                modifier = Modifier.fillMaxWidth().focusRequester(searchFocus).fieldBackground(),
                colors = fieldColors(),
            )
            // The field has to be there before it can take the focus.
            LaunchedEffect(focusWanted) { if (focusWanted) { searchFocus.requestFocus(); focusWanted = false } }
        }
        FilterRow(state, filter, tags)
        val list = recipes
        when {
            // An empty list can't say why until it is known whether anything is archived.
            list == null || (list.isEmpty() && hasArchived == null) -> Text("Loading…")
            list.isEmpty() -> {
                val why = when {
                    filter.archived && hasArchived == false -> Empty.NOTHING_ARCHIVED
                    narrowed -> Empty.NO_MATCH
                    hasArchived == true -> Empty.ALL_ARCHIVED
                    else -> Empty.NO_RECIPES
                }
                EmptyState(
                    why, onClear = { searchOpened = false; state.clearAll() },
                    onShowArchived = { state.setArchived(true) }, onImport,
                )
            }
            layout == LibraryLayout.LIST -> LazyColumn(
                contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(list, key = { it.id }) { RecipeRow(it, graph.images) { onOpen(it.id) } }
            }
            else -> LazyVerticalGrid(
                GridCells.Adaptive(cardMinWidth(LocalDensity.current.fontScale)), contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(list, key = { it.id }) { RecipeCard(it, graph.images) { onOpen(it.id) } }
            }
        }
    }
}

/** The "…" menu: the other layout, and the debug build's actions. */
@Composable
private fun OverflowMenu(state: LibraryState, layout: LibraryLayout, graph: AppGraph, onDebug: (suspend () -> String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconAction(AppIcons.More, "More options", { open = true })
        DropdownMenu(open, onDismissRequest = { open = false }) {
            val (label, other) = when (layout) {
                LibraryLayout.GRID -> "Show as list" to LibraryLayout.LIST
                LibraryLayout.LIST -> "Show as grid" to LibraryLayout.GRID
            }
            DropdownMenuItem(text = { Text(label) }, onClick = { open = false; state.setLayout(other) })
            graph.debugActions.forEach { action ->
                DropdownMenuItem(text = { Text(action.label) }, onClick = { open = false; onDebug(action.run) })
            }
        }
    }
}

/**
 * The narrowest a grid card may be. It grows past 1.3x font size, where long words of a title no longer fit two to a
 * 360dp phone, so that such a phone gets one column.
 */
private fun cardMinWidth(fontScale: Float) = 150.dp * (fontScale - 0.3f).coerceAtLeast(1f)

/** Material's unselected chip has a grey label and a faint border, which reads as disabled; see SecondaryButton. */
@Composable
private fun LibraryChip(label: String, selected: Boolean, onClick: () -> Unit) = FilterChip(
    selected, onClick, label = { Text(label) },
    colors = FilterChipDefaults.filterChipColors(labelColor = MaterialTheme.colorScheme.primary),
    border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selected, borderColor = MaterialTheme.colorScheme.outline),
)

private class Chip(val label: String, val selected: Boolean, val onClick: () -> Unit)

/** "All" and the filters, then the tags in a row of their own, which is there only when there are tags. */
@Composable
private fun FilterRow(state: LibraryState, filter: LibraryFilter, tags: List<String>) {
    val all = filter.copy(query = "") == LibraryFilter()
    val chips = buildList {
        add(Chip("Archived", filter.archived) { state.setArchived(!filter.archived) })
        add(Chip("Cooked", filter.cooked == true) { state.setCooked(true) })
        add(Chip("Not cooked", filter.cooked == false) { state.setCooked(false) })
        for ((stars, label) in listOf(3 to "3 stars and up", 4 to "4 stars and up", 5 to "5 stars")) {
            add(Chip(label, filter.minRating == stars) { state.setMinRating(stars) })
        }
        for (kind in SourceKind.entries) add(Chip(kind.label(), kind in filter.sourceKinds) { state.toggleSource(kind) })
    }
    // A selected tag stays listed even when no recipe on show has it.
    val tagChips = (tags + filter.tags.filter { t -> tags.none { it.equals(t, true) } }).map { tag ->
        Chip("#$tag", filter.tags.any { it.equals(tag, true) }) { state.toggleTag(tag) }
    }
    // No gap: the chips' 48dp touch targets already keep the two rows apart.
    Column {
        ChipRow(chips) { LibraryChip("All", all, state::clearFilters) }
        if (tagChips.isNotEmpty()) ChipRow(tagChips)
    }
}

/** A sliding row: [lead], then the active chips, then the rest, so that what narrows the list is in sight. */
@Composable
private fun ChipRow(chips: List<Chip>, lead: (@Composable () -> Unit)? = null) {
    val ordered = chips.sortedBy { !it.selected }
    val row = rememberLazyListState()
    val active = ordered.filter { it.selected }.map { it.label }
    // A chip chosen further along moves to the front, so the row follows it there.
    LaunchedEffect(active) { row.scrollToItem(0) }
    LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        lead?.let { item { it() } }
        items(ordered) { LibraryChip(it.label, it.selected, it.onClick) }
    }
}

private fun SourceKind.label() = when (this) {
    SourceKind.PDF -> "PDF"; SourceKind.WEB -> "Web"; SourceKind.TEXT -> "Text"
    SourceKind.IMAGE -> "Photo"; SourceKind.YOUTUBE -> "YouTube"; SourceKind.MARKDOWN -> "Markdown"
}

private enum class Empty { NOTHING_ARCHIVED, NO_MATCH, ALL_ARCHIVED, NO_RECIPES }

@Composable
private fun EmptyState(why: Empty, onClear: () -> Unit, onShowArchived: () -> Unit, onImport: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        @Composable
        fun say(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        when (why) {
            Empty.NOTHING_ARCHIVED, Empty.NO_MATCH -> {
                say(if (why == Empty.NOTHING_ARCHIVED) "Nothing archived." else "No recipes match.")
                TextButton(onClick = onClear) { Text("Clear search and filters") }
            }
            Empty.ALL_ARCHIVED -> {
                say("All your recipes are archived.")
                TextButton(onClick = onShowArchived) { Text("Show archived recipes") }
            }
            Empty.NO_RECIPES -> {
                say("No recipes yet.")
                Text("Add one from a link, a photo, a PDF, pasted text or a Markdown file.", textAlign = TextAlign.Center)
                Button(onClick = onImport) { Text("Add a recipe") }
            }
        }
    }
}

@Composable
private fun RecipeRow(r: RecipeSummary, images: ImageStore, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        StoredImage(images, r.heroImage, r.title, Modifier.size(64.dp).clip(MaterialTheme.shapes.small))
        Column(Modifier.weight(1f)) { Caption(r) }
    }
}

@Composable
private fun RecipeCard(r: RecipeSummary, images: ImageStore, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StoredImage(images, r.heroImage, r.title, Modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium))
        Caption(r)
    }
}

/** The title, then the total time and the tags where there are any. Tags are written as on their filter chips. */
@Composable
private fun Caption(r: RecipeSummary) {
    Text(r.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    r.totalTime?.takeIf { it.isNotBlank() }?.let { Detail(it, maxLines = 1) }
    if (r.tags.isNotEmpty()) Detail(r.tags.joinToString(" ") { "#$it" }, maxLines = 2)
}

@Composable
private fun Detail(text: String, maxLines: Int) = Text(
    text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)
