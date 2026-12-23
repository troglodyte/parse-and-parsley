package com.recipeapp.app.importing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PageIntakeTest {
    private fun refused(r: PickResult) = assertIs<PickResult.Refused>(r).message

    @Test fun readsEveryItemInOrder() {
        val r = assertIs<PickResult.Pages>(PageIntake.collect(listOf(1, 2, 3)) { byteArrayOf(it.toByte()) })
        assertEquals(listOf<Byte>(1, 2, 3), r.pages.map { it[0] })
    }

    @Test fun tooManyIsRefusedNotTruncated() {
        var reads = 0
        val msg = refused(PageIntake.collect((1..12).toList(), "shared") { reads++; byteArrayOf(1) })
        assertEquals("You shared 12 images; at most 10 can go into one recipe.", msg)
        assertEquals(0, reads)
    }

    @Test fun unreadableItemsAreCountedAndRefused() {
        val msg = refused(PageIntake.collect(listOf(1, 2, 3, 4)) { if (it % 2 == 0) null else byteArrayOf(1) })
        assertTrue("2 of the 4 images" in msg, msg)
    }

    @Test fun theByteBudgetIsCheckedWhileReading() {
        var reads = 0
        val msg = refused(PageIntake.collect(listOf(1, 2, 3, 4), maxBytes = 25) { reads++; ByteArray(10) })
        assertTrue("too large" in msg, msg)
        assertEquals(3, reads, "stops as soon as the budget is exceeded")
    }

    @Test fun nothingToReadIsRefused() {
        assertTrue(refused(PageIntake.collect(emptyList<Int>()) { byteArrayOf(1) }).isNotBlank())
    }

    @Test fun aRefusalFromAPickerBecomesTheFailureMessage() {
        val state = ImportState(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.test.UnconfinedTestDispatcher()), { error("unused") }, { _, _ -> error("unused") }) { error("unused") }
        state.startPages(PickResult.Refused("You selected 12 images; at most 10 can go into one recipe."))
        val phase = assertIs<ImportPhase.Failed>(state.phase.value)
        assertEquals("You selected 12 images; at most 10 can go into one recipe.", phase.failure.message)
    }
}
