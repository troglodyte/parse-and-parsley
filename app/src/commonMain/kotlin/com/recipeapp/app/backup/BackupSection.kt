package com.recipeapp.app.backup

import com.recipeapp.app.ui.SecondaryButton
import com.recipeapp.app.ui.DialogText
import com.recipeapp.app.ui.SectionTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp

/** The "Backup" part of Settings. Its pieces are spaced by the Settings column. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupSection(state: BackupState) {
    val phase by state.phase.collectAsState()

    SectionTitle("Backup")
    Text("Save all your recipes, photos and shopping list in one file, or restore them from it. The AI key is not included.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = state::save, enabled = !phase.busy) { Text("Save a backup…") }
        SecondaryButton(onClick = state::restore, enabled = !phase.busy) { Text("Restore from a backup…") }
    }
    when (val p = phase) {
        BackupPhase.Idle -> {}
        is BackupPhase.Working -> Text(p.label, style = MaterialTheme.typography.bodySmall)
        is BackupPhase.Done -> Text(p.message, style = MaterialTheme.typography.bodyMedium)
        is BackupPhase.Failed -> Text(p.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        is BackupPhase.Confirming -> AlertDialog(
            onDismissRequest = state::cancel,
            title = { Text("Restore this backup?") },
            text = { DialogText(describePlan(p.plan)) },
            confirmButton = { TextButton(onClick = state::confirm) { Text("Restore") } },
            dismissButton = { TextButton(onClick = state::cancel) { Text("Cancel") } },
        )
    }
}
