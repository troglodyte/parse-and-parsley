package com.recipeapp.core.shopping

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AmountsTest {
    private fun sum(vararg a: Amount, plusSome: Boolean = false) = formatAmounts(addAmounts(a.toList()), plusSome)

    @Test fun sameUnitAdds() = assertEquals("7 cloves", sum(Amount(3.0, null, "clove"), Amount(4.0, null, "clove")))

    @Test fun differentUnitsSideBySide() =
        assertEquals("1½ pounds + 1", sum(Amount(1.5, null, "pound"), Amount(1.0, null, null)))

    @Test fun onePerUnitInFirstSeenOrder() = assertEquals(
        listOf(Amount(3.0, null, "cup"), Amount(1.0, null, null)),
        addAmounts(listOf(Amount(1.0, null, "cup"), Amount(1.0, null, null), Amount(2.0, null, "cup"))),
    )

    @Test fun ranges() {
        assertEquals("2–3", sum(Amount(1.0, 2.0, null), Amount(1.0, null, null)))
        assertEquals("2–3 cups", sum(Amount(1.0, null, "cup"), Amount(1.0, 2.0, "cup")))
    }

    @Test fun fractionsAndDecimals() {
        assertEquals("⅔", sum(Amount(1.0 / 3, null, null), Amount(1.0 / 3, null, null)))
        assertEquals("0.45", sum(Amount(0.45, null, null)))
        assertEquals("2.45", sum(Amount(2.45, null, null)))
        assertEquals("⅛ teaspoon", sum(Amount(0.125, null, "teaspoon")))
        assertEquals("1", sum(Amount(0.999999, null, null)))
        assertEquals("10", sum(Amount(10.0, null, null)))
        assertEquals("1.1 cups", sum(Amount(1.1, null, "cup")))
    }

    @Test fun plurals() {
        assertEquals("1 cup", sum(Amount(1.0, null, "cup")))
        assertEquals("2 pinches", sum(Amount(2.0, null, "pinch")))
        assertEquals("2 handfuls", sum(Amount(2.0, null, "handful")))
        assertEquals("2 bunches", sum(Amount(2.0, null, "bunch")))
    }

    @Test fun plusSome() = assertEquals("2 cups + some", sum(Amount(2.0, null, "cup"), plusSome = true))

    @Test fun none() {
        assertNull(sum())
        assertNull(sum(plusSome = true))
    }
}
