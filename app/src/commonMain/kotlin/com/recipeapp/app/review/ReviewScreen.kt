package com.recipeapp.app.review

import com.recipeapp.app.ui.SecondaryButton
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.recipeapp.app.crop.CropScreen
import com.recipeapp.app.crop.CropState
import com.recipeapp.core.importing.AiChoice
import com.recipeapp.core.importing.ImageCropper
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.recipeapp.app.ui.ScreenHeader

private val WIDE = 840.dp

/** The height kept for the tabs and the editor under what Review has to say. */
private val EDITOR_ROOM = 240.dp

/**
 * The draft beside its source (wide) or as two tabs (narrow). Nothing is saved until Save; Back with unsaved edits asks first.
 * [onLeave] drops the draft, [onSaved] gets the new recipe's id.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ReviewScreen(state: ReviewState, cropper: ImageCropper?, onLeave: () -> Unit, onSaved: (String) -> Unit) {
    val info by state.info.collectAsState()
    val form by state.editor.form.collectAsState()
    val busy by state.busy.collectAsState()
    val message by state.message.collectAsState()
    var confirmLeave by remember { mutableStateOf(false) }
    val hasSource = state.snapshot != null
    var crop by remember { mutableStateOf<CropRequest?>(null) }
    var pickPage by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val back = { if (state.editor.isDirty) confirmLeave = true else onLeave() }
    BackHandler(onBack = back)
    val heroPick: ((Int) -> Unit)? = if (cropper == null) null else { i ->
        scope.launch { state.sourcePages().getOrNull(i)?.let { crop = CropRequest(it, i, true) } }
    }

    val active = crop
    if (active != null && cropper != null) {
        val cropState = remember(active) { CropState(active.bytes, cropper) }
        CropScreen(
            cropState, if (active.hero) "Choose the recipe main image" else "Crop to one recipe",
            onDone = { out ->
                if (active.hero) state.setHeroImage(out) else state.cropPage(active.page, out)
                crop = null
            },
            onCancel = { crop = null },
        )
        return
    }

    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScreenHeader("Review", back) {
            Button(onClick = { onSaved(state.save()) }, enabled = form.title.isNotBlank() && info.multiRecipeCount == 0) { Text("Save") }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // What is said above the editor scrolls by itself once it would leave the editor too little room:
            // at a large font, or with the keyboard up.
            val noticesMax = (maxHeight - EDITOR_ROOM).coerceAtLeast(maxHeight / 4)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.heightIn(max = noticesMax).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (info.handEntered) "Nothing could be read automatically; this one is filled in by hand."
                        else "Read with ${info.provenance.plain()}. Nothing is saved until you press Save.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (info.multiRecipeCount > 0) MultiRecipeBanner(
                        info.multiRecipeCount, info.canCrop && cropper != null, onOne = state::acceptAsOneRecipe,
                        onCrop = {
                            if (state.imagePages().size > 1) pickPage = true else crop = state.imagePages().firstOrNull()?.let { CropRequest(it, 0, false) }
                        },
                    )
                    info.notice?.let { Banner(listOf(it)) }
                    if (info.warnings.isNotEmpty()) Banner(info.warnings.map { it.plain() })
                    RetryRow(state, busy, message)
                }

                BoxWithConstraints(Modifier.fillMaxSize()) {
                    if (!hasSource) EditorPane(state.editor, state.knownTags, Modifier.fillMaxSize())
                    else if (maxWidth >= WIDE) {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            SourcePanel(state, info.unexplained, Modifier.weight(1f).fillMaxSize(), info.lowConfidence, heroPick)
                            EditorPane(state.editor, state.knownTags, Modifier.weight(1.3f).fillMaxSize())
                        }
                    } else {
                        var tab by remember { mutableStateOf(1) }
                        Column(Modifier.fillMaxSize()) {
                            TabRow(selectedTabIndex = tab) {
                                Tab(tab == 0, { tab = 0 }, text = { Text("Source") })
                                Tab(tab == 1, { tab = 1 }, text = { Text("Edit") })
                            }
                            if (tab == 0) SourcePanel(state, info.unexplained, Modifier.fillMaxSize().padding(top = 8.dp), info.lowConfidence, heroPick)
                            else EditorPane(state.editor, state.knownTags, Modifier.fillMaxSize().padding(top = 8.dp))
                        }
                    }
                }
            }
        }
    }

    if (pickPage) AlertDialog(
        onDismissRequest = { pickPage = false },
        title = { Text("Which page has the recipe?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                state.imagePages().forEachIndexed { i, bytes ->
                    SecondaryButton(onClick = { pickPage = false; crop = CropRequest(bytes, i, false) }) { Text("Page ${i + 1}") }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { pickPage = false }) { Text("Cancel") } },
    )
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text("Discard this recipe?") },
        text = { Text("You have changes that are not saved. Nothing has been added to your library.") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; onLeave() }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Keep editing") } },
    )
}

/** What the crop screen is cropping: [page] of the source, for the one-recipe crop or ([hero]) the hero image. */
private class CropRequest(val bytes: ByteArray, val page: Int, val hero: Boolean)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MultiRecipeBanner(count: Int, canCrop: Boolean, onOne: () -> Unit, onCrop: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(8.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("This page looks like it has $count recipes.", color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.titleSmall)
        Text(
            if (canCrop) "Crop to the one you want, or say it is one recipe and the ingredients are grouped by section. You can't save until you choose."
            else "Say it is one recipe and the ingredients are grouped by section, or fix it by editing: delete the lines of the other recipes. You can't save until you choose.",
            color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canCrop) Button(onClick = onCrop) { Text("Crop to one recipe") }
            if (canCrop) SecondaryButton(onClick = onOne) { Text("It's one recipe") } else Button(onClick = onOne) { Text("It's one recipe") }
        }
    }
}

@Composable
private fun Banner(lines: List<String>) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(8.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        lines.forEach { Text("• $it", color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.bodyMedium) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RetryRow(state: ReviewState, busy: Boolean, message: String?) {
    if (!state.canRetry) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (state.onDeviceAvailable) SecondaryButton(onClick = { state.retry(AiChoice.ON_DEVICE) }, enabled = !busy) { Text("Try again with on-device AI") }
        if (state.cloudAvailable) SecondaryButton(onClick = { state.retry(AiChoice.CLOUD) }, enabled = !busy) { Text("Try again with cloud AI") }
        if (busy) Text("Working…", style = MaterialTheme.typography.bodySmall)
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
}
