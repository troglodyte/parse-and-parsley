package com.recipeapp.app.ui

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.recipeapp.core.files.ImageHeader

private const val MAX_LONG_SIDE = 2048

/**
 * Refuses images whose declared size is over the pixel budget (read from the header, nothing allocated), then
 * reads the bounds and decodes subsampled so the bitmap is at most about [MAX_LONG_SIDE] px on its long side.
 */
actual fun decodeImage(bytes: ByteArray): ImageBitmap? {
    if (!ImageHeader.isSafe(bytes)) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_LONG_SIDE) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap() }.getOrNull()
}
