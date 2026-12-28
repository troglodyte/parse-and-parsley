package com.recipeapp.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private const val MAX_SUGGESTIONS = 5

/**
 * The [known] tags that [typed] may be the start of: those that start with it, then those where a later word does.
 * Tags in [taken] are left out. A leading `#` is ignored, because that is how the app shows tags.
 */
internal fun suggestTags(typed: String, known: List<String>, taken: List<String>): List<String> {
    val text = typed.trim().removePrefix("#")
    if (text.isEmpty()) return emptyList()
    val free = known.filter { tag -> taken.none { it.equals(tag, ignoreCase = true) } }
    val (first, rest) = free.partition { it.startsWith(text, ignoreCase = true) }
    return (first + rest.filter { it.contains(" $text", ignoreCase = true) }).take(MAX_SUGGESTIONS)
}

private fun startOfTag(text: String, cursor: Int) = text.lastIndexOf(',', cursor - 1) + 1
private fun endOfTag(text: String, cursor: Int) = text.indexOf(',', cursor).let { if (it < 0) text.length else it }

/** The tag that the cursor is in, in a comma separated text. */
internal fun tagAt(text: String, cursor: Int): String = text.substring(startOfTag(text, cursor), endOfTag(text, cursor)).trim()

/** [text] with [tag] in place of the one at the cursor, and the new cursor. After the last tag comes a comma, for the next. */
internal fun completeTag(text: String, cursor: Int, tag: String): Pair<String, Int> {
    val start = startOfTag(text, cursor)
    val end = endOfTag(text, cursor)
    val upToTag = text.substring(0, start) + (if (start > 0) " " else "") + tag
    val completed = if (end == text.length) "$upToTag, " else upToTag
    return completed + text.substring(end) to completed.length
}

/**
 * [field] with a dropdown of [suggestions] underneath. The list is part of the page, not a popup: a popup moves above
 * the field when the keyboard leaves no room below it. Instead the page scrolls until the list shows.
 */
@Composable
internal fun TagSuggestions(suggestions: List<String>, onPick: (String) -> Unit, field: @Composable () -> Unit) {
    val whole = remember { BringIntoViewRequester() }
    LaunchedEffect(suggestions) {
        if (suggestions.isNotEmpty()) {
            withFrameNanos { } // the list has its size from the next frame on
            whole.bringIntoView()
        }
    }
    Column(Modifier.bringIntoViewRequester(whole)) {
        field()
        if (suggestions.isNotEmpty()) {
            Surface(
                Modifier.fillMaxWidth().padding(top = 4.dp), shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline), shadowElevation = 3.dp,
            ) {
                Column {
                    suggestions.forEach { tag ->
                        Text(
                            "#$tag",
                            // Never focused: a mouse press would take the focus from the field, which closes the list before the click.
                            Modifier.fillMaxWidth().focusProperties { canFocus = false }.clickable(role = Role.Button) { onPick(tag) }
                                .heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = 16.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
    }
}
