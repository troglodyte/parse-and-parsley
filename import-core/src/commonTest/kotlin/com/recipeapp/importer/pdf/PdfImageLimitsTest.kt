package com.recipeapp.importer.pdf

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PdfImageLimitsTest {
    @Test fun typicalRecipePhotoIsAllowed() = assertTrue(PdfImageLimits.allows(488, 325, 40_000))

    @Test fun hugeDeclaredBitmapIsRefusedBeforeDecode() = assertFalse(PdfImageLimits.allows(100_000, 100_000, 1_000))

    @Test fun oversizedStreamIsRefused() = assertFalse(PdfImageLimits.allows(488, 325, PdfImageLimits.MAX_ENCODED_BYTES + 1))

    @Test fun degenerateSizesAreRefused() {
        assertFalse(PdfImageLimits.allows(0, 10, 10))
        assertFalse(PdfImageLimits.allows(10, -1, 10))
        assertFalse(PdfImageLimits.allows(10, 10, -1))
    }
}
