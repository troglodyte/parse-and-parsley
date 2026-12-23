package com.recipeapp.app.drafts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.recipeapp.app.edit.EditState
import com.recipeapp.app.importing.ImportPhase
import com.recipeapp.app.importing.ImportState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop

private const val PAUSE_BEFORE_SAVING_MS = 500L

/**
 * Keeps the draft of whatever is being worked on: [edit] (the recipe on the Edit screen) or the import under review.
 * Changes are stored after a short pause, and at once when the app leaves the foreground, after which the system
 * may kill it without a word.
 */
@Composable
fun DraftAutosave(keeper: DraftKeeper, edit: EditState?, imports: ImportState) {
    val phase by imports.phase.collectAsState()
    val review = (phase as? ImportPhase.Reviewing)?.review
    if (edit != null) LaunchedEffect(keeper, edit) {
        edit.editor.form.collectLatest { delay(PAUSE_BEFORE_SAVING_MS); keeper.keep(edit) }
    }
    if (review != null) LaunchedEffect(keeper, review) {
        // The import itself stored it as it was read; from here on only changes matter.
        combine(review.editor.form, review.info, review.revision) { form, info, revision -> Triple(form, info, revision) }
            .drop(1)
            .collectLatest { delay(PAUSE_BEFORE_SAVING_MS); keeper.keep(review) }
    }
    fun now() {
        edit?.let(keeper::keep)
        review?.let(keeper::keep)
        keeper.flush()
    }
    // Pause too: from the list of recent apps an app can be swiped away before it is ever stopped.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { now() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { now() }
}

/** Offers the waiting draft at the top of the library. Not a dialog: the rest of the app stays usable. */
@Composable
fun DraftCard(keeper: DraftKeeper, onContinue: (Draft) -> Unit) {
    LaunchedEffect(keeper) { keeper.dropOrphan() } // a recipe may have been deleted since the library was last shown
    val draft = keeper.draft ?: return
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(8.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val color = MaterialTheme.colorScheme.onTertiaryContainer
        Text("You have an unfinished recipe", color = color, style = MaterialTheme.typography.titleSmall)
        if (draft.title.isNotBlank()) {
            Text(draft.title, color = color, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onContinue(draft) }) { Text("Continue") }
            TextButton(onClick = keeper::discard) { Text("Discard") }
        }
    }
}
