package com.recipeapp.app

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class AndroidSharerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test fun sharingTextOpensTheShareSheetAndLeavesNoMessage() {
        assertNull(AndroidSharer(app).shareText("Soup", "2 leeks"))

        assertEquals(Intent.ACTION_CHOOSER, shadowOf(app).nextStartedActivity.action)
    }
}
