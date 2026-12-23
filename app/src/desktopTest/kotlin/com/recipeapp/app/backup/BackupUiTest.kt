package com.recipeapp.app.backup

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.recipeapp.app.FakeBackup
import com.recipeapp.app.FakeBackupFiles
import com.recipeapp.app.TestClock
import com.recipeapp.app.TestEnv
import com.recipeapp.app.settings.SettingsScreen
import com.recipeapp.app.settings.SettingsState
import com.recipeapp.core.backup.BackupSummary
import com.recipeapp.core.backup.RestoreResult
import com.recipeapp.core.importing.ConsentPolicy
import com.recipeapp.core.importing.KeyTestResult
import com.recipeapp.core.keys.EnvKeyVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class BackupUiTest {
    private val backup = FakeBackup()
    private var restored = 0

    private fun ComposeUiTest.showSettings(): BackupState {
        val env = TestEnv()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val settings = SettingsState(
            EnvKeyVault(), { KeyTestResult.Ok }, ConsentPolicy(env.repo, env.clock), env.clock, false, scope,
        )
        val state = BackupState(
            scope, FakeBackupFiles(backup), { BackupSummary(0, 0, 0) }, { restorePlan(add = 12, replace = 3, unchanged = 40) },
            { _, _ -> restored++; RestoreResult(12, 3, 0) }, TestClock(), Dispatchers.Unconfined,
        )
        setContent {
            MaterialTheme { Box(Modifier.requiredSize(360.dp, 760.dp)) { Surface { SettingsScreen(settings, state, onBack = {}) } } }
        }
        return state
    }

    private val words = "Adds 12 recipes. Replaces 3 with newer versions from the backup. 40 stay as they are."

    @Test fun restoreAsksAndCancelChangesNothing() = runComposeUiTest {
        showSettings()
        onNodeWithText("Save a backup…").performScrollTo().assertIsDisplayed().assertWidthIsAtLeast(100.dp)
        onNodeWithText("Restore from a backup…").performScrollTo().assertIsDisplayed().performClick()
        onNodeWithText(words).assertIsDisplayed()
        onNodeWithText("Cancel").performClick()
        onNodeWithText(words).assertDoesNotExist()
        assertEquals(0, restored)
        assertEquals(1, backup.closed)
    }

    @Test fun confirmingRestoresAndSaysWhatChanged() = runComposeUiTest {
        showSettings()
        onNodeWithText("Restore from a backup…").performScrollTo().performClick()
        onNodeWithText("Restore").performClick()
        waitForIdle()
        onNodeWithText("Added 12 recipes and updated 3.").assertExists()
        assertEquals(1, restored)
    }
}
