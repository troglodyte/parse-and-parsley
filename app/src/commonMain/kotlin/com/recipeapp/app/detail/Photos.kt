package com.recipeapp.app.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.recipeapp.app.ui.ScreenHeader
import com.recipeapp.app.ui.SecondaryButton
import com.recipeapp.app.ui.StoredImage
import com.recipeapp.core.files.ImageStore
import com.recipeapp.core.model.Recipe

/** What the recipe page can do with photos. [onAdd] and [onChangeMain] are null where no photo can be picked. */
internal class PhotoActions(
    val onOpen: (path: String) -> Unit,
    val onAdd: (() -> Unit)?,
    val adding: Boolean,
    val onChangeMain: (() -> Unit)?,
)

/** The picture at the top of the recipe. With more than one, a swipe shows the next. A tap opens it full screen. */
@Composable
internal fun PicturePager(r: Recipe, images: ImageStore, onOpen: (path: String) -> Unit, modifier: Modifier = Modifier) {
    val pictures = r.pictures

    @Composable
    fun picture(i: Int) = StoredImage(
        images, pictures[i], r.title,
        Modifier.fillMaxSize().clickable(onClickLabel = "Show full screen", role = Role.Button) { onOpen(pictures[i]) }
            .semantics { contentDescription = "Picture ${i + 1} of ${pictures.size}" },
    )
    if (pictures.size == 1) {
        Box(modifier) { picture(0) }
        return
    }
    // Starts over with a new main image, which would otherwise slide in unseen before the picture on show.
    val pager = key(r.heroImage) { rememberPagerState { pictures.size } }
    Box(modifier) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { pictures[it] }) { picture(it) }
        Text(
            "${(pager.currentPage + 1).coerceAtMost(pictures.size)} / ${pictures.size}",
            Modifier.align(Alignment.BottomEnd).padding(12.dp).background(MaterialTheme.colorScheme.surface, CircleShape)
                .padding(horizontal = 12.dp, vertical = 4.dp).clearAndSetSemantics {}, // each picture says its own number
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Every picture of the recipe, uncropped, starting at [start]. The ones from the notes can be made the main image or removed. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PhotoViewer(r: Recipe, images: ImageStore, start: String, onMakeMain: (String) -> Unit, onRemove: (String) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val pictures = r.pictures
    val pager = rememberPagerState(pictures.indexOf(start).coerceAtLeast(0)) { pictures.size }
    var removing by remember { mutableStateOf<String?>(null) }
    // The last picture may just have been removed.
    val current = pager.currentPage.coerceAtMost(pictures.lastIndex)
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScreenHeader(if (pictures.size > 1) "Photo ${current + 1} of ${pictures.size}" else "Photo", onBack = onClose)
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { pictures[it] }, pageSpacing = 16.dp) { i ->
            StoredImage(
                images, pictures[i], r.title,
                Modifier.fillMaxSize().semantics { contentDescription = "Picture ${i + 1} of ${pictures.size}" }, ContentScale.Fit,
            )
        }
        val path = pictures.getOrNull(current)
        if (path != null && path in r.photos) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(onClick = { onMakeMain(path) }) { Text("Set as recipe main image") }
            TextButton(onClick = { removing = path }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
        }
    }
    removing?.let { path ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove this photo?") },
            text = { Text("It will be deleted from the recipe. This can't be undone.") },
            confirmButton = { TextButton(onClick = { removing = null; onRemove(path) }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}
