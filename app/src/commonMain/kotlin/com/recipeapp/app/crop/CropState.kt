package com.recipeapp.app.crop

import com.recipeapp.core.importing.CropRect
import com.recipeapp.core.importing.ImageCropper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Corner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

/**
 * The rectangle being dragged over one image, in 0..1 coordinates. [done] cuts it out with [cropper]; the screen
 * then hands the bytes to its caller. The rectangle never leaves the image and never gets smaller than [MIN_SIDE].
 */
class CropState(val image: ByteArray, private val cropper: ImageCropper, start: CropRect = CropRect(0.05f, 0.05f, 0.95f, 0.95f)) {
    private val _rect = MutableStateFlow(start)
    val rect: StateFlow<CropRect> = _rect

    /** Moves one corner to ([x], [y]) (fractions of the image); the opposite corner stays. */
    fun dragCorner(corner: Corner, x: Float, y: Float) {
        val r = _rect.value
        val cx = x.coerceIn(0f, 1f); val cy = y.coerceIn(0f, 1f)
        val left = if (corner == Corner.TOP_LEFT || corner == Corner.BOTTOM_LEFT) cx.coerceAtMost(r.right - MIN_SIDE) else r.left
        val right = if (corner == Corner.TOP_RIGHT || corner == Corner.BOTTOM_RIGHT) cx.coerceAtLeast(r.left + MIN_SIDE) else r.right
        val top = if (corner == Corner.TOP_LEFT || corner == Corner.TOP_RIGHT) cy.coerceAtMost(r.bottom - MIN_SIDE) else r.top
        val bottom = if (corner == Corner.BOTTOM_LEFT || corner == Corner.BOTTOM_RIGHT) cy.coerceAtLeast(r.top + MIN_SIDE) else r.bottom
        _rect.value = CropRect(left, top, right, bottom)
    }

    /** Slides the whole rectangle by ([dx], [dy]) fractions, stopping at the image edges. */
    fun move(dx: Float, dy: Float) {
        val r = _rect.value
        val mx = dx.coerceIn(-r.left, 1f - r.right)
        val my = dy.coerceIn(-r.top, 1f - r.bottom)
        _rect.value = CropRect(r.left + mx, r.top + my, r.right + mx, r.bottom + my)
    }

    /** The cropped JPEG bytes, or null when the image can't be decoded. */
    fun done(): ByteArray? = cropper.crop(image, _rect.value)

    companion object { const val MIN_SIDE = 0.05f }
}
