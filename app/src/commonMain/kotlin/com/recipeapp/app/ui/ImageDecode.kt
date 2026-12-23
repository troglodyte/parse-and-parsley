package com.recipeapp.app.ui

import androidx.compose.ui.graphics.ImageBitmap

/** Decodes JPEG/PNG/WebP bytes, or null when they aren't an image. (Simpler than Coil for files from [com.recipeapp.core.files.ImageStore].) */
expect fun decodeImage(bytes: ByteArray): ImageBitmap?
