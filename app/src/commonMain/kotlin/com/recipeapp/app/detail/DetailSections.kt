package com.recipeapp.app.detail

import com.recipeapp.app.ui.fieldColors
import com.recipeapp.app.ui.fieldBackground
import com.recipeapp.app.ui.SecondaryButton
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.stateDescription
import com.recipeapp.app.ui.AppIcons
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.recipeapp.app.ui.StoredImage
import com.recipeapp.app.ui.decodeImage
import com.recipeapp.core.files.ImageStore
import com.recipeapp.app.ui.formatDate
import com.recipeapp.core.model.Recipe
import com.recipeapp.app.ui.SectionTitle
import com.recipeapp.app.ui.Stars
import com.recipeapp.app.ui.TagSuggestions
import com.recipeapp.app.ui.suggestTags

@Composable
internal fun NotesEditor(r: Recipe, state: DetailState, images: ImageStore, photoActions: PhotoActions) {
    var text by remember(r.notes) { mutableStateOf(r.notes) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle("Notes")
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().fieldBackground(), placeholder = { Text("Your notes (Markdown)") }, minLines = 2, colors = fieldColors())
        if (text != r.notes) Button(onClick = { state.saveNotes(text) }) { Text("Save notes") }
        if (r.photos.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            r.photos.forEachIndexed { i, path ->
                StoredImage(
                    images, path, r.title,
                    Modifier.size(96.dp).clip(MaterialTheme.shapes.small)
                        .clickable(onClickLabel = "Show full screen", role = Role.Button) { photoActions.onOpen(path) }
                        .semantics { contentDescription = "Notes photo ${i + 1} of ${r.photos.size}" },
                )
            }
        }
        photoActions.onAdd?.let { add ->
            SecondaryButton(onClick = add, enabled = !photoActions.adding) { Text(if (photoActions.adding) "Adding photos…" else "Add photos") }
        }
    }
}

@Composable
internal fun CookedLog(r: Recipe, state: DetailState) {
    var marking by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle("Cooked")
        Button(onClick = { marking = true }) { Text("Mark cooked") }
        if (r.cooked.isEmpty()) Text("Not cooked yet.", style = MaterialTheme.typography.bodySmall)
        r.cooked.forEach { e ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatDate(e.cookedAt) + (e.note?.let { " — $it" } ?: ""), Modifier.weight(1f))
                TextButton(onClick = { state.removeCooked(e.id) }) { Text("Remove") }
            }
        }
    }
    if (marking) MarkCookedDialog(
        r.rating, onSave = { rating, note -> marking = false; state.markCooked(rating, note) }, onDismiss = { marking = false },
    )
}

/** Nothing is stored until Save. The rating is the recipe's own, the one shown at the top of its page. */
@Composable
private fun MarkCookedDialog(currentRating: Int, onSave: (rating: Int, note: String) -> Unit, onDismiss: () -> Unit) {
    var rating by rememberSaveable { mutableStateOf(currentRating) }
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mark as cooked") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Your rating")
                Stars(rating, onRate = { rating = if (it == rating) 0 else it }, size = 30)
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth().fieldBackground(), label = { Text("Note (optional)") }, singleLine = true, colors = fieldColors())
            }
        },
        confirmButton = { TextButton(onClick = { onSave(rating, note) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun TagsEditor(r: Recipe, state: DetailState) {
    var draft by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val knownTags = remember(r.tags) { state.knownTags() }
    fun add() { if (draft.isNotBlank()) { state.setTags(r.tags + draft); draft = "" } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionTitle("Tags")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            r.tags.forEach { t ->
                InputChip(
                    false, { state.setTags(r.tags - t) }, label = { Text("#$t") },
                    trailingIcon = { Icon(AppIcons.Close, contentDescription = "Remove", Modifier.size(18.dp)) },
                )
            }
        }
        TagSuggestions(
            if (focused) suggestTags(draft, knownTags, taken = r.tags) else emptyList(),
            onPick = { state.setTags(r.tags + it); draft = "" },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(draft, { draft = it }, Modifier.weight(1f).fieldBackground().onFocusChanged { focused = it.isFocused }, placeholder = { Text("Add a tag") }, singleLine = true, colors = fieldColors())
                SecondaryButton(onClick = ::add, enabled = draft.isNotBlank()) { Text("Add tag") }
            }
        }
    }
}

@Composable
internal fun Original(state: DetailState, onSetHero: ((ByteArray) -> Unit)?) {
    val original = state.original ?: return
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton(onClick = { open = !open }, modifier = Modifier.semantics { stateDescription = if (open) "Open" else "Closed" }) {
            Text("Original", style = MaterialTheme.typography.titleLarge)
            Icon(if (open) AppIcons.Collapse else AppIcons.Expand, contentDescription = null, Modifier.padding(start = 8.dp))
        }
        if (open) {
            original.sourceUrl?.let { SourceLink(it, MaterialTheme.typography.bodyMedium) }
            original.snapshotText?.takeIf { it.isNotBlank() }?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall) } }
            val pages = remember(state) { state.snapshotImages().mapNotNull { bytes -> decodeImage(bytes)?.let { bytes to it } } }
            pages.forEachIndexed { i, (bytes, page) ->
                Image(page, "Original page ${i + 1}", Modifier.fillMaxWidth())
                if (onSetHero != null) SecondaryButton(onClick = { onSetHero(bytes) }) { Text("Set as recipe main image") }
            }
        }
    }
}

/** Opens only http(s) links; any other scheme from an imported file is shown as plain text. */
@Composable
internal fun SourceLink(url: String, style: TextStyle) {
    val uri = LocalUriHandler.current
    val safe = openableWebUrl(url)
    if (safe == null) {
        Text(url, style = style)
    } else {
        Text(
            safe, color = MaterialTheme.colorScheme.primary, style = style,
            modifier = Modifier.clickable { runCatching { uri.openUri(safe) } }.heightIn(min = 48.dp).wrapContentHeight(),
        )
    }
}
