package com.recipeapp.app.crop

import com.recipeapp.app.ui.SecondaryButton
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.recipeapp.app.ui.ScreenHeader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.recipeapp.app.ui.decodeImage
import com.recipeapp.core.importing.CropRect

private val HANDLE_RADIUS = 9.dp
private val HANDLE_BORDER = 2.dp
/** How far from a corner a touch still takes it: about half a fingertip-sized (48 dp) target, plus some slack. */
private val GRAB_RADIUS = 28.dp

/**
 * One image with a draggable rectangle (drag a corner to resize, drag inside to move). [title] says what the crop is for.
 * Done returns the cropped bytes; Cancel returns nothing. A crop that fails shows a message and stays open.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun CropScreen(state: CropState, title: String, onDone: (ByteArray) -> Unit, onCancel: () -> Unit) {
    val bitmap = remember(state) { decodeImage(state.image) }
    val rect by state.rect.collectAsState()
    var failed by remember { mutableStateOf(false) }
    // System Back leaves the crop, not the screen it was opened from.
    BackHandler(onBack = onCancel)
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScreenHeader(title, onBack = onCancel)
        Text("Drag the corners to choose the area; drag inside to move it.", style = MaterialTheme.typography.bodySmall)
        Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
            if (bitmap == null) Text("This image can't be shown.", color = MaterialTheme.colorScheme.error)
            else {
                // The overlay is laid over the image with the same fit, so its size is the picture's size.
                val aspect = bitmap.width.toFloat() / bitmap.height
                Box(Modifier.aspectRatio(aspect)) {
                    Image(bitmap, "Page to crop", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    CropOverlay(state, rect, Modifier.fillMaxSize())
                }
            }
        }
        if (failed) Text("Could not crop this image.", color = MaterialTheme.colorScheme.error)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { state.done()?.let(onDone) ?: run { failed = true } }, enabled = bitmap != null) { Text("Done") }
            SecondaryButton(onClick = onCancel) { Text("Cancel") }
        }
    }
}

@Composable
private fun CropOverlay(state: CropState, rect: CropRect, modifier: Modifier) {
    val handle = MaterialTheme.colorScheme.primary
    val frame = MaterialTheme.colorScheme.surface
    val scrim = MaterialTheme.colorScheme.scrim
    Canvas(
        modifier.pointerInput(state) {
            awaitEachGesture {
                // Chosen where the finger lands: detectDragGestures reports the start only after the finger has moved off it.
                val down = awaitFirstDown()
                val corner = nearestCorner(state.rect.value, down.position, size.toSize(), GRAB_RADIUS.toPx())
                drag(down.id) { change ->
                    val dx = change.positionChange().x / size.width
                    val dy = change.positionChange().y / size.height
                    change.consume()
                    val r = state.rect.value
                    when (corner) {
                        Corner.TOP_LEFT -> state.dragCorner(corner, r.left + dx, r.top + dy)
                        Corner.TOP_RIGHT -> state.dragCorner(corner, r.right + dx, r.top + dy)
                        Corner.BOTTOM_LEFT -> state.dragCorner(corner, r.left + dx, r.bottom + dy)
                        Corner.BOTTOM_RIGHT -> state.dragCorner(corner, r.right + dx, r.bottom + dy)
                        null -> state.move(dx, dy)
                    }
                }
            }
        },
    ) {
        val tl = Offset(rect.left * size.width, rect.top * size.height)
        val box = Size((rect.right - rect.left) * size.width, (rect.bottom - rect.top) * size.height)
        val shade = scrim.copy(alpha = 0.45f)
        // Dim everything outside the rectangle.
        drawRect(shade, Offset.Zero, Size(size.width, tl.y))
        drawRect(shade, Offset(0f, tl.y + box.height), Size(size.width, size.height - tl.y - box.height))
        drawRect(shade, Offset(0f, tl.y), Size(tl.x, box.height))
        drawRect(shade, Offset(tl.x + box.width, tl.y), Size(size.width - tl.x - box.width, box.height))
        drawRect(frame, tl, box, style = Stroke(width = 3f))
        listOf(tl, tl.copy(x = tl.x + box.width), tl.copy(y = tl.y + box.height), Offset(tl.x + box.width, tl.y + box.height)).forEach {
            drawCircle(frame, HANDLE_RADIUS.toPx(), it)
            drawCircle(handle, (HANDLE_RADIUS - HANDLE_BORDER).toPx(), it)
        }
    }
}

/** The corner of [rect] (fractions of [size]) closest to [at], or null when none is within [radius] pixels. */
private fun nearestCorner(rect: CropRect, at: Offset, size: Size, radius: Float): Corner? = mapOf(
    Corner.TOP_LEFT to Offset(rect.left, rect.top), Corner.TOP_RIGHT to Offset(rect.right, rect.top),
    Corner.BOTTOM_LEFT to Offset(rect.left, rect.bottom), Corner.BOTTOM_RIGHT to Offset(rect.right, rect.bottom),
).mapValues { (_, p) -> (Offset(p.x * size.width, p.y * size.height) - at).getDistance() }
    .minBy { it.value }.takeIf { it.value <= radius }?.key
