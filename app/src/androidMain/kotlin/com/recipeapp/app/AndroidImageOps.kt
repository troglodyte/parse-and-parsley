package com.recipeapp.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.media.ExifInterface
import com.recipeapp.core.files.ImageHeader
import com.recipeapp.core.importing.CropRect
import com.recipeapp.core.importing.ImageCropper
import com.recipeapp.core.importing.ImageScaler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** Smallest power-of-two `inSampleSize` that brings the long side of a [w] x [h] image to at most [maxLongSide] px. */
internal fun sampleSizeFor(w: Int, h: Int, maxLongSide: Int): Int {
    var sample = 1
    while (maxOf(w, h) / sample > maxLongSide) sample *= 2
    return sample
}

private fun Bitmap.toJpeg(quality: Int): ByteArray {
    // JPEG has no alpha: flatten onto white so transparent screenshots don't turn black.
    val flat = if (hasAlpha()) Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
        Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(this@toJpeg, 0f, 0f, null) }
    } else this
    val out = ByteArrayOutputStream()
    flat.compress(Bitmap.CompressFormat.JPEG, quality, out)
    if (flat !== this) flat.recycle()
    return out.toByteArray()
}

/**
 * Android [ImageScaler]: refuses images over the [ImageHeader.MAX_IMAGE_PIXELS] budget (nothing allocated), decodes subsampled
 * (the same `inSampleSize` approach as `decodeImage`), applies the EXIF rotation of gallery photos, then fits the
 * result inside the requested box (never enlarging) and writes JPEG.
 */
class AndroidImageScaler(private val quality: Int = 85) : ImageScaler {
    override fun scale(image: ByteArray, maxWidth: Int, maxHeight: Int): ByteArray? {
        // Image-import path only: the larger budget is safe because the decode below subsamples (inSampleSize).
        if (!ImageHeader.isSafe(image, ImageHeader.MAX_IMAGE_PIXELS)) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(image, 0, image.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        // Subsample to no less than the target (long side of the box), then a final exact resize below.
        val sample = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxOf(maxWidth, maxHeight) * 2)
        val decoded = runCatching {
            BitmapFactory.decodeByteArray(image, 0, image.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull() ?: return null
        val matrix = Matrix()
        orientationMatrix(image)?.let { matrix.postConcat(it) }
        val rotated = if (matrix.isIdentity) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        val factor = minOf(1.0, maxWidth.toDouble() / rotated.width, maxHeight.toDouble() / rotated.height)
        val fitted = if (factor < 1.0) {
            Bitmap.createScaledBitmap(rotated, maxOf(1, (rotated.width * factor).toInt()), maxOf(1, (rotated.height * factor).toInt()), true)
        } else rotated
        return try { fitted.toJpeg(quality) } finally {
            if (fitted !== rotated) fitted.recycle()
            if (rotated !== decoded) rotated.recycle()
            decoded.recycle()
        }
    }

    private fun orientationMatrix(image: ByteArray): Matrix? {
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(image)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return null
        }
        return m
    }
}

/**
 * Android [ImageCropper]: decodes only the requested region ([BitmapRegionDecoder], subsampled so the output's long
 * side is about [MAX_LONG_SIDE] px) after the [ImageHeader] pixel-budget check. JPEG out. Works on stored pages, which
 * are already upright (the scaler bakes in EXIF rotation).
 */
class AndroidImageCropper(private val quality: Int = 90) : ImageCropper {
    override fun crop(image: ByteArray, rect: CropRect): ByteArray? {
        if (!ImageHeader.isSafe(image)) return null
        @Suppress("DEPRECATION") // the 3-argument overload needs API 31; minSdk is 26
        val decoder = runCatching { BitmapRegionDecoder.newInstance(image, 0, image.size, false) }.getOrNull() ?: return null
        try {
            val x = (rect.left * decoder.width).toInt().coerceIn(0, decoder.width - 1)
            val y = (rect.top * decoder.height).toInt().coerceIn(0, decoder.height - 1)
            val w = ((rect.right * decoder.width).toInt() - x).coerceIn(1, decoder.width - x)
            val h = ((rect.bottom * decoder.height).toInt() - y).coerceIn(1, decoder.height - y)
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSizeFor(w, h, MAX_LONG_SIDE) }
            val bitmap = runCatching { decoder.decodeRegion(Rect(x, y, x + w, y + h), options) }.getOrNull() ?: return null
            return try { bitmap.toJpeg(quality) } finally { bitmap.recycle() }
        } finally { decoder.recycle() }
    }

    private companion object { const val MAX_LONG_SIDE = 2400 }
}
