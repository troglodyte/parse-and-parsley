package com.recipeapp.core.importing

/** A rectangle inside an image in 0..1 coordinates (left/top/right/bottom as fractions of width/height). */
data class CropRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init {
        require(left in 0f..1f && right in 0f..1f && top in 0f..1f && bottom in 0f..1f) { "crop outside the image" }
        require(right > left && bottom > top) { "empty crop" }
    }

    companion object { val FULL = CropRect(0f, 0f, 1f, 1f) }
}

/** Cuts [CropRect] out of an image. JVM: `JavaImageCropper`. Android: C4 (null in the graph until then). */
fun interface ImageCropper {
    /** JPEG bytes of the cropped area, or null if [image] can't be decoded. */
    fun crop(image: ByteArray, rect: CropRect): ByteArray?
}
