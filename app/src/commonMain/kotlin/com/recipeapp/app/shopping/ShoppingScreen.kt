package com.recipeapp.app.shopping

import com.recipeapp.app.ui.fieldColors
import com.recipeapp.app.ui.fieldBackground
import com.recipeapp.app.ui.SecondaryButton
import androidx.compose.material3.Icon
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.recipeapp.app.AppGraph
import com.recipeapp.core.shopping.ListEntry
import com.recipeapp.core.shopping.ShoppingView
import com.recipeapp.core.shopping.StoreCategory
import com.recipeapp.app.ui.AppIcons
import com.recipeapp.app.ui.ScreenHeader

@Composable
fun ShoppingScreen(graph: AppGraph, onBack: (() -> Unit)?) {
    val scope = rememberCoroutineScope()
    val state = remember(graph) { ShoppingState(graph.shopping, graph.repository, graph.sharer, scope) }
    val mode by state.mode.collectAsState()
    val view by state.view.collectAsState()
    val message by state.message.collectAsState()
    val details by state.details.collectAsState()

    // A plain Box: App already keeps every screen inside the safe area.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 760.dp).fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Header(state, view, onBack)
            ModeButtons(mode, state::setMode)
            AddField(state)
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            view?.let { Items(it, state) } ?: Text("Loading…")
        }
    }
    details?.let { Details(it, state) }
}

@Composable
private fun Header(state: ShoppingState, view: ShoppingView?, onBack: (() -> Unit)?) {
    var confirmClear by remember { mutableStateOf(false) }
    val anythingToBuy = view?.sections?.any { it.entries.isNotEmpty() } == true
    val anything = view != null && (view.sections.isNotEmpty() || view.done.isNotEmpty())

    ScreenHeader("Shopping", onBack) {
        TextButton(onClick = { confirmClear = true }, enabled = anything) { Text("Clear") }
        TextButton(onClick = { state.send() }, enabled = anythingToBuy) { Text("Send") }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear the whole list?") },
        text = { Text("Every item is removed, ticked ones included. This can't be undone.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; state.clearAll() }) { Text("Clear list") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
}

/** No check mark on the selected one: its fill shows which it is, and the labels need the room at large font sizes. */
@Composable
private fun ModeButtons(mode: ShoppingMode, onPick: (ShoppingMode) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        ShoppingMode.entries.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option == mode, onClick = { onPick(option) },
                shape = SegmentedButtonDefaults.itemShape(i, ShoppingMode.entries.size),
                modifier = Modifier.heightIn(min = 48.dp), icon = {},
                // The theme's pale selected fill is too faint to tell the two halves apart.
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primary,
                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) { Text(option.label, textAlign = TextAlign.Center) }
        }
    }
}

private val ShoppingMode.label get() = when (this) {
    ShoppingMode.COMBINED -> "Combined"; ShoppingMode.BY_RECIPE -> "By recipe"
}

@Composable
private fun AddField(state: ShoppingState) {
    var draft by rememberSaveable { mutableStateOf("") }
    fun add() { if (state.add(draft)) draft = "" }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            draft, { draft = it }, Modifier.weight(1f).fieldBackground(), placeholder = { Text("Add item") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
            colors = fieldColors(),
        )
        Button(onClick = ::add, enabled = draft.isNotBlank()) { Text("Add") }
    }
}

@Composable
private fun Items(view: ShoppingView, state: ShoppingState) {
    if (view.sections.isEmpty() && view.done.isEmpty()) {
        Text(
            "Your shopping list is empty. Open a recipe and choose “Add to shopping list”, or type an item above.",
            Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        view.sections.forEach { section ->
            item(key = "section ${section.additionId ?: section.title}") {
                SectionHeader(section.title, section.additionId?.let { id -> "Remove" to { state.removeRecipe(id) } })
            }
            itemsIndexed(section.entries, key = { _, entry -> entry.lines.first().id }) { i, entry ->
                DividedEntry(entry, first = i == 0, ticked = false, state)
            }
        }
        if (view.done.isNotEmpty()) {
            item(key = "done") {
                HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SectionHeader("Done (${view.done.size})", "Clear done" to { state.clearDone() })
            }
            itemsIndexed(view.done, key = { _, entry -> entry.lines.first().id }) { i, entry ->
                DividedEntry(entry, first = i == 0, ticked = true, state)
            }
        }
        item(key = "end") { Box(Modifier.padding(24.dp)) }
    }
}

@Composable
private fun SectionHeader(title: String, action: Pair<String, () -> Unit>?) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f).semantics { heading() })
        action?.let { (label, onClick) -> TextButton(onClick = onClick) { Text(label) } }
    }
}

@Composable
private fun DividedEntry(entry: ListEntry, first: Boolean, ticked: Boolean, state: ShoppingState) {
    Column {
        if (!first) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        EntryRow(entry, ticked, state)
    }
}

/** The name wraps in whatever the amount leaves; a long amount wraps too, so neither is cut off. */
@Composable
private fun EntryRow(entry: ListEntry, ticked: Boolean, state: ShoppingState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            ticked, { state.toggle(entry) },
            Modifier.semantics { contentDescription = "${if (ticked) "Untick" else "Tick"} ${entry.name}" },
        )
        Row(
            Modifier.weight(1f).clickable { state.openDetails(entry) }.heightIn(min = 48.dp).padding(start = 4.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            val struck = if (ticked) TextDecoration.LineThrough else null
            Column(Modifier.weight(1f)) {
                Text(entry.name, textDecoration = struck)
                entry.recipeTitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            entry.amount?.let {
                Text(
                    it, Modifier.widthIn(max = 150.dp), textAlign = TextAlign.End, textDecoration = struck,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Details(entry: ListEntry, state: ShoppingState) {
    AlertDialog(
        onDismissRequest = state::closeDetails,
        title = { Text(entry.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                entry.lines.forEach { line ->
                    Column {
                        Text(line.raw)
                        Text(
                            line.recipeTitle ?: "Added by hand",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                CategoryPicker(entry.category) { state.setCategory(entry, it) }
            }
        },
        confirmButton = { TextButton(onClick = state::closeDetails) { Text("Close") } },
        dismissButton = {
            TextButton(onClick = { state.remove(entry) }) { Text("Remove item", color = MaterialTheme.colorScheme.error) }
        },
    )
}

@Composable
private fun CategoryPicker(current: StoreCategory, onPick: (StoreCategory) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text("Category", style = MaterialTheme.typography.labelLarge)
        Box {
            SecondaryButton(onClick = { open = true }) {
                Text(current.label)
                Icon(AppIcons.Expand, contentDescription = null, Modifier.padding(start = 8.dp))
            }
            DropdownMenu(open, onDismissRequest = { open = false }) {
                StoreCategory.entries.forEach { category ->
                    DropdownMenuItem(text = { Text(category.label) }, onClick = { open = false; onPick(category) })
                }
            }
        }
    }
}
