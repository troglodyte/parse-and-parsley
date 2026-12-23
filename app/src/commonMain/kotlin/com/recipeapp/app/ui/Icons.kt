package com.recipeapp.app.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** A 24 dp line icon from SVG path data. Its black is replaced by the tint of the [Icon] that draws it. */
private fun icon(name: String, path: String, filled: Boolean = false, strokeWidth: Float = 1.7f): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(path),
        fill = if (filled) SolidColor(Color.Black) else null,
        stroke = SolidColor(Color.Black), strokeLineWidth = strokeWidth,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()

private const val STAR = "M12 3.5l2.6 5.3 5.9.9-4.25 4.1 1 5.8L12 16.9l-5.25 2.7 1-5.8L3.5 9.7l5.9-.9z"

/** Hand-written so that no icon library is needed for this handful. */
object AppIcons {
    val Back = icon("Back", "M19 12H5M11 6l-6 6 6 6")
    // Zero-length lines: the round caps make them dots, as wide as the stroke. A thin one all but vanishes.
    val More = icon("More", "M12 5.5h.01M12 12h.01M12 18.5h.01", strokeWidth = 3f)
    val Search = icon("Search", "M4 10.5a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0M15.5 15.5L20 20")
    val Add = icon("Add", "M12 5v14M5 12h14")
    val Close = icon("Close", "M6 6l12 12M18 6L6 18")
    /** An open book. */
    val Recipes = icon("Recipes", "M12 6.5C10 5 7 4.5 4 5v13c3-.5 6 0 8 1.5 2-1.5 5-2 8-1.5V5c-3-.5-6 0-8 1.5zM12 6.5v13")
    /** A basket. */
    val Shopping = icon("Shopping", "M3.5 9.5h17l-1.7 9a2 2 0 0 1-2 1.5H7.2a2 2 0 0 1-2-1.5zM8 9.5l3-5.5M16 9.5l-3-5.5")
    /** Sliders. */
    val Settings = icon("Settings", "M4 7h9M17 7h3M4 17h3M11 17h9M13 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M7 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0")
    val Star = icon("Star", STAR, filled = true)
    val StarOutline = icon("StarOutline", STAR)
    val Up = icon("Up", "M12 19V5M6 11l6-6 6 6")
    val Down = icon("Down", "M12 5v14M6 13l6 6 6-6")
    val Expand = icon("Expand", "M6 9l6 6 6-6")
    val Collapse = icon("Collapse", "M6 15l6-6 6 6")
}

/** An icon button with a 48 dp target; [label] is what a screen reader says. */
@Composable
fun IconAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    IconButton(onClick, modifier.size(48.dp), enabled = enabled) { Icon(icon, contentDescription = label) }
}
