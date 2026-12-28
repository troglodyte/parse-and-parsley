package com.recipeapp.app.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Image
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.recipeapp.core.files.ImageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SectionTitle(title: String) = Text(
    title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(top = 8.dp).semantics { heading() },
)

/** Every outlined button. Material's own has a grey label and a faint border, which reads as disabled. */
@Composable
fun SecondaryButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    OutlinedButton(
        onClick, modifier, enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
        border = BorderStroke(1.dp, if (enabled) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant),
        content = content,
    )

/** The colors of every outlined text field: white, to stand off the page's background. */
@Composable
fun fieldColors(): TextFieldColors = MaterialTheme.colorScheme.surface.let {
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = it, unfocusedContainerColor = it, disabledContainerColor = it, errorContainerColor = it,
    )
}

/**
 * For every field with [fieldColors]. Material cuts the whole container, fill included, out from behind a floating label,
 * so the page showed through inside the border. This paints white from the border's top edge down.
 */
@Composable
fun Modifier.fieldBackground(): Modifier {
    val color = MaterialTheme.colorScheme.surface
    val shape = OutlinedTextFieldDefaults.shape
    // The room Material leaves above the border for the label: half the label's line.
    val labelLine = MaterialTheme.typography.bodySmall.lineHeight
    return drawBehind {
        val top = labelLine.toPx() / 2
        translate(top = top) { drawOutline(shape.createOutline(Size(size.width, size.height - top), layoutDirection, this), color) }
    }
}

/** A dialog's message. It scrolls, because a dialog cuts off what doesn't fit (a long message, a large font). */
@Composable
fun DialogText(text: String) = Text(text, Modifier.verticalScroll(rememberScrollState()))

/** Loads an image from the store off the main thread; falls back to a tinted box with [fallback]'s first letter. */
@Composable
fun StoredImage(images: ImageStore, path: String?, fallback: String, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val bitmap by produceState<ImageBitmap?>(null, images, path) {
        value = path?.let { p -> withContext(Dispatchers.Default) { images.read(p)?.let(::decodeImage) } }
    }
    bitmap?.let {
        Image(it, contentDescription = null, modifier = modifier, contentScale = contentScale)
    } ?: Box(modifier.background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Text(fallback.take(1).uppercase(), fontSize = 28.sp, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

/** Five stars; tapping star n calls [onRate] (null = read only). [size] is the star's width in dp. */
@Composable
fun Stars(rating: Int, onRate: ((Int) -> Unit)? = null, size: Int = 22) {
    Row(Modifier.semantics { contentDescription = "Rating $rating of 5" }) {
        for (n in 1..5) {
            val target = if (onRate == null) Modifier else
                Modifier.size(48.dp).clickable(role = Role.Button) { onRate(n) }.semantics { contentDescription = "Rate $n" }
            Box(target, contentAlignment = Alignment.Center) {
                Icon(
                    if (n <= rating) AppIcons.Star else AppIcons.StarOutline, contentDescription = null, Modifier.size(size.dp),
                    tint = if (n <= rating) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

/** Offset of the system time zone from UTC, in milliseconds, at [epochMillis]. */
expect fun systemOffsetMillis(epochMillis: Long): Long

/** Calendar date in the system time zone as `2026-12-21`; [offsetMillis] is injectable for tests. */
fun formatDate(epochMillis: Long, offsetMillis: Long = systemOffsetMillis(epochMillis)): String {
    val z = (epochMillis + offsetMillis).floorDiv(86_400_000L) + 719_468
    val era = z.floorDiv(146_097L)
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = doy - (153 * mp + 2) / 5 + 1
    val m = if (mp < 10) mp + 3 else mp - 9
    val y = yoe + era * 400 + if (m <= 2) 1 else 0
    return "$y-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
}
