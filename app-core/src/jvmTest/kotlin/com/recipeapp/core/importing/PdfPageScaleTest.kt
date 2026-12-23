package com.recipeapp.core.importing

import com.recipeapp.core.importing.PdfPageRenderer.Companion.MAX_HEIGHT_PX
import com.recipeapp.core.importing.PdfPageRenderer.Companion.WIDTH_PX
import com.recipeapp.core.importing.PdfPageRenderer.Companion.scaleFor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PdfPageScaleTest {
    @Test fun letterPageFillsWidth() = assertEquals(WIDTH_PX / 612f, scaleFor(612f, 792f))

    @Test fun tallStripIsBoundedByHeight() {
        val scale = scaleFor(10f, 1_000_000f)!!
        assertTrue(1_000_000f * scale <= MAX_HEIGHT_PX + 0.5f)
        assertTrue(10f * scale <= WIDTH_PX)
    }

    @Test fun degeneratePagesAreSkipped() {
        for ((w, h) in listOf(0f to 792f, 612f to 0f, 0.001f to 792f, Float.NaN to 792f, Float.POSITIVE_INFINITY to 1f)) {
            assertNull(scaleFor(w, h), "$w x $h")
        }
    }
}
