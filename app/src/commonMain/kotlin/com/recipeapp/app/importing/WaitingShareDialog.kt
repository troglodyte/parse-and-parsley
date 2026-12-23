package com.recipeapp.app.importing

import com.recipeapp.app.ui.DialogText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.recipeapp.core.importing.ImportSource

/**
 * Shown when [share] arrives while a recipe has unsaved work, which opening the share would lose.
 * A refused share has nothing to open, so it only shows its reason.
 */
@Composable
fun WaitingShareDialog(share: ImportSource, onOpen: () -> Unit, onKeepEditing: () -> Unit) {
    if (share is ImportSource.Rejected) AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text("Can't open what was shared") },
        text = { DialogText(share.message) },
        confirmButton = { TextButton(onClick = onKeepEditing) { Text("OK") } },
    ) else AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text("Open what was shared?") },
        text = { DialogText("This recipe has work that is not saved, and opening the share discards it. If you keep editing, share it again when you are done.") },
        confirmButton = { TextButton(onClick = onOpen) { Text("Discard and open") } },
        dismissButton = { TextButton(onClick = onKeepEditing) { Text("Keep editing") } },
    )
}
