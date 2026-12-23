package com.recipeapp.app

import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals

class AppIconTest {
    @Test
    fun windowIconIsPackagedAndDecodes() = assertEquals(Size(256f, 256f), appIcon().intrinsicSize)
}
