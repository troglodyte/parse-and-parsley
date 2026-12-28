package com.recipeapp.app.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.recipeapp.app.review.EditorPane
import com.recipeapp.app.review.OriginalText
import androidx.compose.ui.backhandler.BackHandler
import com.recipeapp.app.ui.ScreenHeader

private val WIDE = 840.dp

/** Edit an existing recipe with the same editor as Review. Back (button or system back) discards unsaved edits after asking. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun EditScreen(state: EditState, onLeave: () -> Unit, onSaved: () -> Unit) {
    val form by state.editor.form.collectAsState()
    var confirmLeave by remember { mutableStateOf(false) }
    val original = state.original
    val back = { if (state.editor.isDirty) confirmLeave = true else onLeave() }
    BackHandler(onBack = back)

    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScreenHeader("Edit recipe", back) {
            Button(onClick = { state.save(); onSaved() }, enabled = form.title.isNotBlank()) { Text("Save") }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (original == null) EditorPane(state.editor, state.knownTags, Modifier.fillMaxSize())
            else if (maxWidth >= WIDE) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    OriginalText(original.sourceUrl, original.snapshotText, Modifier.weight(1f).fillMaxSize())
                    EditorPane(state.editor, state.knownTags, Modifier.weight(1.3f).fillMaxSize())
                }
            } else {
                var tab by remember { mutableStateOf(1) }
                Column(Modifier.fillMaxSize()) {
                    TabRow(selectedTabIndex = tab) {
                        Tab(tab == 0, { tab = 0 }, text = { Text("Source") })
                        Tab(tab == 1, { tab = 1 }, text = { Text("Edit") })
                    }
                    if (tab == 0) OriginalText(original.sourceUrl, original.snapshotText, Modifier.fillMaxSize().padding(top = 8.dp))
                    else EditorPane(state.editor, state.knownTags, Modifier.fillMaxSize().padding(top = 8.dp))
                }
            }
        }
    }

    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text("Discard your changes?") },
        text = { Text("The recipe stays as it was last saved.") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; onLeave() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Keep editing") } },
    )
}
