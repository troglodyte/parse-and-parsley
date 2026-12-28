package com.recipeapp.app.detail

import com.recipeapp.app.ui.SectionTitle
import com.recipeapp.app.ui.DialogText
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import com.recipeapp.app.ui.TitleLine
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.recipeapp.app.AppGraph
import com.recipeapp.app.crop.CropScreen
import com.recipeapp.app.crop.CropState
import com.recipeapp.app.ui.AppIcons
import com.recipeapp.app.ui.IconAction
import com.recipeapp.app.ui.KeepScreenOn
import com.recipeapp.app.ui.ScreenHeader
import com.recipeapp.app.ui.Stars
import com.recipeapp.core.files.ImageStore
import com.recipeapp.core.model.Recipe
import kotlinx.coroutines.launch

private val PAGE_MAX_WIDTH = 760.dp
private val PHOTO_MAX_HEIGHT = 320.dp

@Composable
fun DetailScreen(graph: AppGraph, id: String, onBack: () -> Unit, onEdit: (String) -> Unit, onViewList: () -> Unit) {
    val state = remember(graph, id) { DetailState(id, graph.repository, graph.shopping, graph.images, graph.sharer, graph.clock, graph.scaler) }
    val recipe by state.recipe.collectAsState()
    val askAgain by state.askAgain.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }
    var cropping by remember { mutableStateOf<ByteArray?>(null) }
    var viewing by remember { mutableStateOf<String?>(null) } // the path of the picture shown full screen
    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()

    val r = recipe
    if (r == null) {
        Column(Modifier.fillMaxSize().padding(24.dp)) { Text("This recipe is gone."); Button(onClick = onBack) { Text("Back") } }
        return
    }
    val toCrop = cropping
    val cropper = graph.cropper
    val toView = viewing?.takeIf { it in r.pictures }
    val covered = toView != null || (toCrop != null && cropper != null)
    val picker = graph.imagePicker.takeIf { graph.scaler != null }
    KeepScreenOn()
    // The page stays under what covers it, so that its place and any unsaved note are still there afterwards.
    Box(if (covered) Modifier.clearAndSetSemantics {} else Modifier) {
        RecipePage(
            r, state, graph.images, list,
            onBack = onBack, onEdit = { onEdit(id) }, onDelete = { confirmDelete = true }, onViewList = onViewList,
            onSetHero = if (cropper == null) null else { bytes -> cropping = bytes },
            photos = PhotoActions(
                onOpen = { viewing = it },
                onAdd = picker?.let { { scope.launch { it.pick()?.let { picked -> adding = true; try { state.addPhotos(picked) } finally { adding = false } } } } },
                adding = adding,
                onChangeMain = picker?.takeIf { cropper != null }?.let { { scope.launch { it.pick()?.let { picked -> cropping = state.photoToCrop(picked) } } } },
            ),
        )
    }
    // Shows the new main image, which may be far above.
    fun showTop() { scope.launch { list.scrollToItem(0) } }
    if (toCrop != null && cropper != null) Cover {
        val cropState = remember(toCrop) { CropState(toCrop, cropper) }
        CropScreen(cropState, "Choose the recipe main image", onDone = { state.setHeroImage(it); cropping = null; showTop() }, onCancel = { cropping = null })
    } else if (toView != null) Cover {
        PhotoViewer(
            r, graph.images, toView,
            onMakeMain = { state.makeMainImage(it); viewing = null; showTop() },
            onRemove = { state.removePhoto(it); viewing = null },
            onClose = { viewing = null },
        )
    }
    if (askAgain) AlertDialog(
        onDismissRequest = state::dismissAskAgain,
        text = { Text("Already on your list. Add it again?") },
        confirmButton = { TextButton(onClick = { state.addToList(again = true) }) { Text("Add again") } },
        dismissButton = { TextButton(onClick = state::dismissAskAgain) { Text("Cancel") } },
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this recipe?") },
        text = { DialogText("“${r.title}” and its cooked log will be removed. This can't be undone.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; state.delete() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

/** A full screen over the recipe page, which takes no touches while it is there. */
@Composable
private fun Cover(content: @Composable () -> Unit) =
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content)

/** The recipe, laid out to cook from: what to get out, then what to do. Back and "More options" stay put. */
@Composable
private fun RecipePage(
    r: Recipe,
    state: DetailState,
    images: ImageStore,
    list: LazyListState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onViewList: () -> Unit,
    onSetHero: ((ByteArray) -> Unit)?,
    photos: PhotoActions,
) {
    val listNotice by state.listNotice.collectAsState()
    val message by state.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    // What the last share came to. Shown over the page, since it may be scrolled anywhere, until dismissed:
    // on desktop it is the only record of where the file was saved.
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Indefinite)
            state.clearMessage()
        }
    }
    val scrolled by remember { derivedStateOf { list.canScrollBackward } }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val width = minOf(maxWidth, PAGE_MAX_WIDTH)
        Box(Modifier.width(width).fillMaxHeight()) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 48.dp)) {
                if (r.pictures.isNotEmpty()) {
                    item {
                        PicturePager(r, images, photos.onOpen, Modifier.fillMaxWidth().height(minOf(width * 0.75f, PHOTO_MAX_HEIGHT)))
                    }
                    padded { Box(Modifier.padding(top = 8.dp)) { ScreenHeader(r.title) } }
                } else {
                    item { TitleWithoutPhoto(r.title) }
                }
                padded { Header(r, state) }
                r.description?.takeIf { it.isNotBlank() }?.let { padded { Text(it, style = MaterialTheme.typography.bodyLarge) } }
                ingredients(r)
                steps(r)
                padded {
                    Column {
                        Button(onClick = { state.addToList() }) { Text("Add to shopping list") }
                        // Below the button, so nothing moves under a second tap.
                        listNotice?.let { AddedNotice(it, onViewList) }
                    }
                }
                padded { NotesEditor(r, state, images, photos) }
                padded { CookedLog(r, state) }
                padded { TagsEditor(r, state) }
                padded { Original(state, onSetHero) }
            }
            TopButtons(r, state, onPhoto = r.pictures.isNotEmpty(), scrolled = scrolled, onBack, onEdit, onDelete, photos.onChangeMain)
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

/** The title of a page without a photo: between the places of the two buttons, like any header. */
@Composable
private fun TitleWithoutPhoto(title: String) {
    Box(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp)) {
        TitleLine(title, start = { Spacer(Modifier.size(48.dp)) }, end = { Spacer(Modifier.size(48.dp)) }, titleMargin = 8.dp)
    }
}

/** A list item with the page's side margins. */
private fun LazyListScope.padded(content: @Composable () -> Unit) =
    item { Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)) { content() } }

private fun LazyListScope.ingredients(r: Recipe) {
    padded { SectionTitle("Ingredients") }
    r.ingredientGroups.forEach { group ->
        group.name?.let { name ->
            padded { Text(name, Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
        }
        itemsIndexed(group.ingredients) { i, ingredient ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    ingredientText(ingredient), Modifier.padding(vertical = 10.dp),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 25.sp),
                )
            }
        }
    }
}

private fun LazyListScope.steps(r: Recipe) {
    padded { SectionTitle("Steps") }
    itemsIndexed(r.steps) { i, step ->
        val style = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 29.sp)
        // In sp, so that the column grows with the phone's font size along with the numbers in it.
        val numberWidth = with(LocalDensity.current) { 28.sp.toDp() }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${i + 1}", Modifier.widthIn(min = numberWidth),
                style = style, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
            )
            Text(step, Modifier.weight(1f), style = style)
        }
    }
}

/**
 * Back and "More options", fixed at the top of the page. Over a photo each has a white circle. Without one they
 * are plain, and gain a solid bar once the page has scrolled, so that no text runs between them.
 */
@Composable
private fun TopButtons(
    r: Recipe,
    state: DetailState,
    onPhoto: Boolean,
    scrolled: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onChangeMain: (() -> Unit)?,
) {
    val bar = if (!onPhoto && scrolled) {
        // Takes the touches too, so that nothing hidden under the bar can be pressed.
        Modifier.background(MaterialTheme.colorScheme.background).pointerInput(Unit) {}
    } else {
        Modifier
    }
    val circle = if (onPhoto) Modifier.background(MaterialTheme.colorScheme.surface, CircleShape) else Modifier
    // Green like every header's icons.
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
        Row(Modifier.fillMaxWidth().then(bar).padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Box(circle) { IconAction(AppIcons.Back, "Back", onBack) }
            Box(circle) { MoreOptions(r, state, onEdit, onDelete, onChangeMain) }
        }
    }
}

@Composable
private fun MoreOptions(r: Recipe, state: DetailState, onEdit: () -> Unit, onDelete: () -> Unit, onChangeMain: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    IconAction(AppIcons.More, "More options", { open = true })
    DropdownMenu(open, onDismissRequest = { open = false }) {
        @Composable
        fun entry(label: String, color: Color = Color.Unspecified, action: () -> Unit) =
            DropdownMenuItem(text = { Text(label, color = color) }, onClick = { open = false; action() })
        entry("Edit", action = onEdit)
        onChangeMain?.let { entry(if (r.heroImage == null) "Add main image" else "Change main image", action = it) }
        entry("Share text") { state.shareText() }
        entry("Share file") { state.shareFile() }
        entry(if (r.archived) "Unarchive" else "Archive") { state.toggleArchived() }
        entry("Delete", MaterialTheme.colorScheme.error, onDelete)
    }
}

/** What follows the title: yield and times, where it is from, the rating. */
@Composable
private fun Header(r: Recipe, state: DetailState) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val meta = listOfNotNull(
            r.yield?.let { "Yield: $it" }, r.prepTime?.let { "Prep: $it" }, r.cookTime?.let { "Cook: $it" }, r.totalTime?.let { "Total: $it" },
        ).joinToString("  ·  ")
        if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodyMedium)
        r.attribution?.let { Text("By $it", style = MaterialTheme.typography.bodySmall) }
        r.sourceUrl?.let { SourceLink(it, MaterialTheme.typography.bodySmall) }
        Stars(r.rating, onRate = state::setRating, size = 30)
        if (r.archived) Text("Archived", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun AddedNotice(notice: ListNotice, onViewList: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(notice.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (notice.canView) TextButton(onClick = onViewList) { Text("View list") }
    }
}
