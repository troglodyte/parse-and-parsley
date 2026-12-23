package com.recipeapp.app

import com.recipeapp.app.ui.formatDate
import kotlin.test.Test
import kotlin.test.assertEquals

class FormatDateTest {
    // 2026-12-21T01:30:00Z
    private val t = 1_797_816_600_000L

    @Test fun utcOffsetZero() = assertEquals("2026-12-21", formatDate(t, 0))
    @Test fun westOffsetCrossesToPreviousDay() = assertEquals("2026-12-20", formatDate(t, -5 * 3_600_000L))
    @Test fun eastOffsetCrossesToNextDay() = assertEquals("2026-12-22", formatDate(t + 20 * 3_600_000L, 5 * 3_600_000L))
}

class FormatQuantityTest {
    @Test fun wholeNumbersLoseTheDecimal() = assertEquals("2", com.recipeapp.app.review.formatQuantity(2.0))
    @Test fun fractionsStay() = assertEquals("0.5", com.recipeapp.app.review.formatQuantity(0.5))
    @Test fun aThirdIsKeptShort() = assertEquals("0.333", com.recipeapp.app.review.formatQuantity(1.0 / 3))
}
