package com.recipeapp.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A screen's top line: back arrow (when [onBack] is given), title and [actions]. A long title wraps, so none of it is lost. */
@Composable
fun ScreenHeader(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    TitleLine(title, start = { onBack?.let { IconAction(AppIcons.Back, "Back", it) } }, end = actions)
}

/**
 * [title] between [start] and [end]. If one of its words is too wide for the room left there (a large font, a long
 * word) the title goes on a line of its own below them, so that the word isn't cut in two. [titleMargin] is kept
 * clear on both sides of the title.
 */
@Composable
fun TitleLine(title: String, start: @Composable () -> Unit, end: @Composable RowScope.() -> Unit, titleMargin: Dp = 0.dp) {
    Layout(
        content = {
            // The header's icons are green like its title; buttons keep their own colors.
            Box { CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) { start() } }
            Text(
                title, Modifier.padding(horizontal = titleMargin).semantics { heading() },
                style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) { end() }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { (startItem, titleItem, endItem), constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val left = startItem.measure(loose)
        val right = endItem.measure(loose)
        val room = (width - left.width - right.width).coerceAtLeast(0)
        // A text's minimum width is that of its widest word.
        val beside = titleItem.minIntrinsicWidth(Constraints.Infinity) <= room
        val text = titleItem.measure(loose.copy(maxWidth = if (beside) room else width))
        val top = maxOf(left.height, right.height)
        // As tall as a button even without one, so that every screen's title sits at the same height.
        val height = if (beside) maxOf(top, text.height, 48.dp.roundToPx()) else top + text.height
        layout(width, height) {
            val line = if (beside) height else top
            left.placeRelative(0, (line - left.height) / 2)
            right.placeRelative(width - right.width, (line - right.height) / 2)
            if (beside) text.placeRelative(left.width, (height - text.height) / 2) else text.placeRelative(0, top)
        }
    }
}
