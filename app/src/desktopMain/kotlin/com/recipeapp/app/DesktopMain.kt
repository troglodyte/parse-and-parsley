package com.recipeapp.app

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import org.jetbrains.skia.Image

fun main() {
    val graph = createDesktopGraph()
    val icon = appIcon()
    application {
        Window(onCloseRequest = ::exitApplication, title = "Parse and Parsley", icon = icon) { App(graph) }
    }
}

/** The window icon, rendered from docs/brand/logo.svg. */
internal fun appIcon(): Painter {
    val bytes = checkNotNull(AppGraph::class.java.getResourceAsStream("/app-icon.png")) { "app-icon.png is missing" }.use { it.readBytes() }
    return BitmapPainter(Image.makeFromEncoded(bytes).toComposeImageBitmap())
}
