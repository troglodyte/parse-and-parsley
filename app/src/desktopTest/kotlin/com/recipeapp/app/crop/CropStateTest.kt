package com.recipeapp.app.crop

import com.recipeapp.core.importing.CropRect
import com.recipeapp.core.importing.ImageCropper
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CropStateTest {
    private val seen = mutableListOf<CropRect>()
    private val cropper = ImageCropper { _, rect -> seen += rect; byteArrayOf(42) }
    private fun state() = CropState(byteArrayOf(1), cropper, CropRect(0.2f, 0.2f, 0.8f, 0.8f))

    @Test fun draggingACornerMovesOnlyThatCorner() {
        val s = state()
        s.dragCorner(Corner.TOP_LEFT, 0.1f, 0.3f)
        assertEquals(CropRect(0.1f, 0.3f, 0.8f, 0.8f), s.rect.value)
        s.dragCorner(Corner.BOTTOM_RIGHT, 0.9f, 0.95f)
        assertEquals(CropRect(0.1f, 0.3f, 0.9f, 0.95f), s.rect.value)
    }

    @Test fun cornersStayInsideTheImageAndKeepAMinimumSize() {
        val s = state()
        s.dragCorner(Corner.TOP_LEFT, -1f, -1f)
        assertEquals(CropRect(0f, 0f, 0.8f, 0.8f), s.rect.value)
        s.dragCorner(Corner.BOTTOM_RIGHT, 0f, 0f)
        assertEquals(CropState.MIN_SIDE, s.rect.value.right)
        assertEquals(CropState.MIN_SIDE, s.rect.value.bottom)
        s.dragCorner(Corner.TOP_RIGHT, 5f, 5f)
        assertEquals(1f, s.rect.value.right)
    }

    @Test fun movingKeepsTheSizeAndStopsAtTheEdges() {
        val s = state()
        s.move(0.1f, -0.1f)
        assertEquals(0.3f, s.rect.value.left, 1e-5f); assertEquals(0.1f, s.rect.value.top, 1e-5f)
        s.move(5f, 5f)
        assertEquals(CropRect(0.4f, 0.4f, 1f, 1f).right, s.rect.value.right)
        assertEquals(0.6f, s.rect.value.right - s.rect.value.left, 1e-5f)
    }

    @Test fun doneCropsTheCurrentRectangle() {
        val s = state()
        s.dragCorner(Corner.TOP_LEFT, 0.25f, 0.25f)
        assertContentEquals(byteArrayOf(42), s.done())
        assertEquals(listOf(CropRect(0.25f, 0.25f, 0.8f, 0.8f)), seen)
    }

    @Test fun doneIsNullWhenTheImageCannotBeDecoded() {
        assertNull(CropState(byteArrayOf(1), { _, _ -> null }).done())
    }
}
