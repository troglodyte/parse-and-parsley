package com.recipeapp.app.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.recipeapp.core.files.ImageHeader

/** The declared size is checked from the header first, so a decompression bomb is refused before Skia allocates. */
actual fun decodeImage(bytes: ByteArray): ImageBitmap? {
    if (!ImageHeader.isSafe(bytes)) return null
    return runCatching { org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
}
