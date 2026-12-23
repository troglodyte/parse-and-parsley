package com.recipeapp.app

import android.graphics.BitmapFactory
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.recipeapp.core.files.ImageHeader
import com.recipeapp.core.ocr.ImageTextReader
import com.recipeapp.core.ocr.OcrBox
import com.recipeapp.core.ocr.OcrElement
import com.recipeapp.core.ocr.OcrLine
import com.recipeapp.core.ocr.OcrPage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * [ImageTextReader] on ML Kit's bundled Latin text recognizer (v2, runs offline, no model download).
 * Line confidence is `Text.Line.getConfidence()` (0..1, available since text-recognition 16.0); a line that reports
 * none is taken as 1.0. Returns null if the image can't be decoded or recognition fails, so the caller keeps its
 * "no reader" message instead of crashing.
 */
class MlKitTextReader : ImageTextReader {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    override suspend fun read(image: ByteArray): OcrPage? {
        if (!ImageHeader.isSafe(image)) return null
        val bitmap = BitmapFactory.decodeByteArray(image, 0, image.size) ?: return null
        val width = bitmap.width
        val height = bitmap.height
        // ML Kit may still be reading the bitmap after this coroutine is cancelled, so it is recycled only when the
        // task itself completes (success, failure or cancel), never in a finally here.
        val text = suspendCancellableCoroutine<Text?> { cont ->
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { if (cont.isActive) cont.resume(it) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                .addOnCanceledListener { if (cont.isActive) cont.resume(null) }
                .addOnCompleteListener { bitmap.recycle() }
        }
        return text?.let { OcrPage(width, height, it.textBlocks.flatMap { b -> b.lines }.map(::toLine)) }
    }

    private fun toLine(line: Text.Line) = OcrLine(
        text = line.text,
        box = (line.boundingBox ?: Rect()).toBox(),
        confidence = line.confidence.takeIf { it in 0f..1f } ?: 1f,
        elements = line.elements.map { OcrElement(it.text, (it.boundingBox ?: Rect()).toBox()) },
    )

    private fun Rect.toBox() = OcrBox(left, top, right, bottom)
}
