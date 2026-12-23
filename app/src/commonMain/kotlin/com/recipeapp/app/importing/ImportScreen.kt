package com.recipeapp.app.importing

import com.recipeapp.app.ui.fieldColors
import com.recipeapp.app.ui.fieldBackground
import com.recipeapp.app.ui.SecondaryButton
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.recipeapp.app.ui.AppIcons
import com.recipeapp.app.ui.ScreenHeader
import com.recipeapp.core.importing.ImportSource
import kotlinx.coroutines.launch

/** Choose a source → progress → (failure explanation | hand-off to Review). [onReview] fires once a draft is ready. */
@Composable
fun ImportScreen(
    state: ImportState,
    picker: FilePicker,
    scanner: DocumentScanner? = null,
    images: ImagePicker? = null,
    onBack: () -> Unit,
    onReview: () -> Unit,
    onSettings: () -> Unit,
) {
    val phase by state.phase.collectAsState()
    val current = phase
    val typed = rememberTyped()
    LaunchedEffect(current) { if (current is ImportPhase.Reviewing) onReview() }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize().padding(horizontal = 16.dp)) {
            ScreenHeader("Add a recipe", onBack = { state.reset(); onBack() })
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (current) {
                    ImportPhase.Idle -> Entry(state, typed, picker, scanner, images)
                    is ImportPhase.Working -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.padding(4.dp))
                        Text(current.label, Modifier.weight(1f, fill = false))
                        TextButton(onClick = { state.reset() }) { Text("Cancel") }
                    }
                    is ImportPhase.Failed -> Failure(state, current.failure, onSettings)
                    is ImportPhase.Reviewing -> Text("Opening the review…")
                }
            }
        }
    }
}

private const val MAX_PASTE_LINES = 200

/** What the entry screen has been given. */
private class Typed(
    url: MutableState<String>, text: MutableState<String>, pasteOpen: MutableState<Boolean>, scrolledForShare: MutableState<Int?>,
) {
    var url by url
    var text by text
    /** True whenever there is text: it only gets there through the open field or a share, and the row won't close on it. */
    var pasteOpen by pasteOpen
    var scrolledForShare by scrolledForShare
}

/** Held by the screen, not by [Entry], which is gone while an import runs or has failed. */
@Composable
private fun rememberTyped(): Typed {
    val url = rememberSaveable { mutableStateOf("") }
    val text = rememberSaveable { mutableStateOf("") }
    val pasteOpen = rememberSaveable { mutableStateOf(false) }
    val scrolledForShare = rememberSaveable { mutableStateOf<Int?>(null) }
    return remember { Typed(url, text, pasteOpen, scrolledForShare) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Entry(state: ImportState, typed: Typed, picker: FilePicker, scanner: DocumentScanner?, images: ImagePicker?) {
    val textInView = remember { BringIntoViewRequester() }
    // Set by a tap or a new share, and not saved: coming back to the screen must not move it.
    var scrollToText by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shared by state.prefill.collectAsState()
    // A shared link or text fills its box; a shared file waits above. Nothing is read until the user presses Import.
    LaunchedEffect(shared) {
        when (val s = shared) {
            is ImportSource.Url -> typed.url = s.url
            is ImportSource.Text -> {
                typed.text = s.text
                typed.pasteOpen = true
                if (state.shareCount != typed.scrolledForShare) {
                    typed.scrolledForShare = state.shareCount
                    scrollToText = true
                }
            }
            else -> {}
        }
    }
    val sharedFile = when (shared) {
        is ImportSource.PdfBytes -> "a PDF"
        is ImportSource.MarkdownFile -> "a Markdown file"
        is ImportSource.Images -> (shared as ImportSource.Images).pages.size.let { if (it == 1) "an image" else "$it images" }
        else -> null
    }
    if (sharedFile != null) {
        Text("Shared with this app: $sharedFile", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { shared?.let(state::start) }) { Text("Import shared file") }
            SecondaryButton(onClick = state::reset) { Text("Discard") }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
    OutlinedTextField(typed.url, { if (it.length <= ShareIntake.MAX_TEXT_CHARS) typed.url = it }, label = { Text("Web page or YouTube link") }, singleLine = true, modifier = Modifier.fillMaxWidth().fieldBackground(), colors = fieldColors())
    Button(onClick = { state.start(sharedTextSource(typed.url)) }, enabled = typed.url.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text("Import link")
    }
    Column {
        val divider = @Composable { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
        SourceRow("Take a photo", "Cookbook or magazine pages", available = scanner != null) {
            scope.launch { scanner?.scan()?.let(state::startPages) }
        }
        divider()
        SourceRow("Choose images", "Photos or screenshots, one or more pages", available = images != null) {
            scope.launch { images?.pick()?.let(state::startPages) }
        }
        divider()
        SourceRow("Choose a file", "PDF, Markdown or a zip from this app") {
            scope.launch { picker.pick()?.let(state::startFile) }
        }
        divider()
        // With text in the field the row can't close it, so it shows no chevron.
        SourceRow("Paste text", "Type or paste a whole recipe", expanded = typed.pasteOpen, chevron = typed.text.isEmpty()) {
            val opening = !typed.pasteOpen
            typed.pasteOpen = opening || typed.text.isNotEmpty()
            if (opening) scrollToText = true
        }
    }
    if (typed.pasteOpen) {
        // The field may open below the fold, so scroll to it.
        LaunchedEffect(scrollToText) {
            if (scrollToText) {
                withFrameNanos {} // the field has to be laid out before it can be scrolled to
                textInView.bringIntoView()
                scrollToText = false
            }
        }
        // Refused whole: a recipe cut off somewhere in the middle would be easy to miss.
        var tooLong by remember { mutableStateOf(false) }
        OutlinedTextField(
            typed.text, { tooLong = it.length > ShareIntake.MAX_TEXT_CHARS; if (!tooLong) typed.text = it },
            label = { Text("Paste the recipe text") }, isError = tooLong,
            modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp).bringIntoViewRequester(textInView).fieldBackground(),
            // A field as tall as thousands of lines can't be laid out and crashes; past this it scrolls within itself.
            maxLines = MAX_PASTE_LINES,
            colors = fieldColors(),
        )
        if (tooLong) Text(ShareIntake.TEXT_TOO_LONG, color = MaterialTheme.colorScheme.error)
        Button(onClick = { state.start(ImportSource.Text(typed.text)) }, enabled = typed.text.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("Import text")
        }
    }
}

/**
 * One way to add a recipe, the whole row being the button. An unavailable one says so in place of [help].
 * [expanded] is given for the row that opens something below it.
 */
@Composable
private fun SourceRow(
    title: String, help: String, available: Boolean = true, expanded: Boolean? = null, chevron: Boolean = true, onClick: () -> Unit,
) {
    val state = if (expanded == null) Modifier else Modifier.semantics { stateDescription = if (expanded) "Open" else "Closed" }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = available, role = Role.Button, onClick = onClick).then(state)
            .heightIn(min = 56.dp).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            val ink = MaterialTheme.colorScheme.onSurface
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (available) ink else ink.copy(alpha = 0.38f))
            Text(
                if (available) help else "Not available on desktop",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (expanded != null && chevron) {
            Icon(if (expanded) AppIcons.Collapse else AppIcons.Expand, contentDescription = null, Modifier.testTag("chevron"))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Failure(state: ImportState, failure: ImportFailed, onSettings: () -> Unit) {
    Text(failure.message, color = MaterialTheme.colorScheme.error)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (failure.next) {
            NextAction.ALLOW_CLOUD -> Button(onClick = state::retryWithCloud) { Text("Try with cloud AI") }
            NextAction.OPEN_SETTINGS -> Button(onClick = onSettings) { Text("Open Settings") }
            NextAction.NONE -> {}
        }
        SecondaryButton(onClick = state::reset) { Text("Start over") }
    }
}
