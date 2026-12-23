package com.recipeapp.core.ocr

import kotlinx.serialization.Serializable

/** A rectangle in image pixels, origin top-left (the shape of Android's `Rect`). */
@Serializable
data class OcrBox(val left: Int, val top: Int, val right: Int, val bottom: Int)

/** One recognised word or symbol run. */
@Serializable
data class OcrElement(val text: String, val box: OcrBox)

/** One recognised line. [confidence] is 0..1; a reader that gives none reports 1.0. */
@Serializable
data class OcrLine(val text: String, val box: OcrBox, val confidence: Float, val elements: List<OcrElement>)

/** The text found on one image, with [width] and [height] in pixels. Also the JSON format of `corpus/ocr/` fixtures. */
@Serializable
data class OcrPage(val width: Int, val height: Int, val lines: List<OcrLine>)

/** Reads text from an image on the device. */
fun interface ImageTextReader {
    /** Null means no reader is available on this device (desktop, or ML Kit missing); an empty page means no text was found. */
    suspend fun read(image: ByteArray): OcrPage?
}
