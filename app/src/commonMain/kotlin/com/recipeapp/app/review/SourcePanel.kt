package com.recipeapp.app.review

import com.recipeapp.app.ui.SecondaryButton
import com.recipeapp.app.ui.SectionTitle
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.recipeapp.app.detail.SourceLink
import com.recipeapp.app.ui.decodeImage

/**
 * The original: link, PDF page images, and the text with lines the extractor could not explain highlighted.
 */
@Composable
fun SourcePanel(
    state: ReviewState, unexplained: List<String>, modifier: Modifier = Modifier,
    lowConfidence: List<String> = emptyList(),
    /** Called with the page number (0-based) when "Set as recipe main image" is pressed; null hides the button. */
    onSetHero: ((Int) -> Unit)? = null,
) {
    val snapshot = state.snapshot ?: return
    val pages by produceState<List<ImageBitmap>>(emptyList(), state, state.snapshot) { value = state.sourcePages().mapNotNull(::decodeImage) }
    val marked = unexplained + lowConfidence
    val lines = remember(snapshot, marked) { state.sourceLines() }
    val url = snapshot.sourceUrl ?: state.editor.form.value.sourceUrl

    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item { SectionTitle("Original") }
        url?.let { item { SourceLink(it, MaterialTheme.typography.bodyMedium) } }
        if (marked.isNotEmpty()) item {
            Text(
                if (lowConfidence.isEmpty()) "Highlighted lines were not used in the recipe."
                else "Highlighted lines were not used in the recipe, or were hard to read.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        itemsIndexed(pages) { i, page ->
            Image(page, contentDescription = "Original page", modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), contentScale = ContentScale.FillWidth)
            if (onSetHero != null) SecondaryButton(onClick = { onSetHero(i) }) { Text("Set as recipe main image") }
        }
        items(lines) { line ->
            val mark = if (line.unexplained) Modifier.background(MaterialTheme.colorScheme.errorContainer) else Modifier
            Text(line.text.ifEmpty { " " }, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().then(mark))
        }
    }
}

/** Link and snapshot text of an existing recipe's import, for edit mode (no highlights, no page images). */
@Composable
fun OriginalText(sourceUrl: String?, text: String?, modifier: Modifier = Modifier) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item { SectionTitle("Original") }
        sourceUrl?.let { item { SourceLink(it, MaterialTheme.typography.bodyMedium) } }
        items(text.orEmpty().lines()) { line -> Text(line.ifEmpty { " " }, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth()) }
    }
}
