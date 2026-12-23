package com.recipeapp.app.backup

import com.recipeapp.app.FakeBackup
import com.recipeapp.app.FakeBackupFiles
import com.recipeapp.app.TestClock
import com.recipeapp.core.backup.BackupException
import com.recipeapp.core.backup.BackupSummary
import com.recipeapp.core.backup.RestorePlan
import com.recipeapp.core.backup.RestoreResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

fun restorePlan(add: Int = 0, replace: Int = 0, unchanged: Int = 0, shopping: Int = 0) =
    RestorePlan(0, List(add) { "a$it" }, List(replace) { "r$it" }, unchanged, shopping)

@OptIn(ExperimentalCoroutinesApi::class)
class BackupStateTest {
    private val files = FakeBackupFiles()
    private val backup = FakeBackup()
    private var summary: () -> BackupSummary = { BackupSummary(42, 5, 0) }
    private var plan: () -> RestorePlan = { restorePlan(add = 2) }
    private var result: () -> RestoreResult = { RestoreResult(2, 0, 0) }
    private var restored = 0
    private lateinit var scope: CoroutineScope

    private fun TestScope.state(): BackupState {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        scope = CoroutineScope(dispatcher + Job())
        files.next = backup
        return BackupState(
            scope, files, { summary() }, { plan() }, { _, _ -> restored++; result() }, TestClock(1_700_000_000_000), dispatcher,
        )
    }

    private val BackupState.message get() = assertIs<BackupPhase.Done>(phase.value).message
    private val BackupState.failure get() = assertIs<BackupPhase.Failed>(phase.value).message

    @Test fun savingReportsTheRecipeCountUnderADatedName() = runTest {
        val s = state()
        s.save()
        assertEquals("Saved 42 recipes.", s.message)
        assertEquals("parse-and-parsley-backup-2023-11-14.zip", files.suggested)
    }

    @Test fun savingMentionsMissingImages() = runTest {
        val s = state()
        summary = { BackupSummary(1, 0, 1) }
        s.save()
        assertEquals("Saved 1 recipe. 1 image was missing from this device and isn't in the backup.", s.message)
        summary = { BackupSummary(3, 0, 2) }
        s.save()
        assertEquals("Saved 3 recipes. 2 images were missing from this device and aren't in the backup.", s.message)
    }

    @Test fun cancellingTheSaveDialogSaysNothing() = runTest {
        val s = state()
        files.cancelSave = true
        s.save()
        assertEquals(BackupPhase.Idle, s.phase.value)
    }

    @Test fun aFailedSaveShowsTheBackupsOwnWordsOrAPlainSentence() = runTest {
        val s = state()
        summary = { throw BackupException("No room.") }
        s.save()
        assertEquals("No room.", s.failure)
        summary = { error("boom") }
        s.save()
        assertEquals("The backup could not be saved.", s.failure)
    }

    @Test fun cancellationIsNotReportedAsAFailure() = runTest {
        val s = state()
        summary = { throw CancellationException("stop") }
        s.save()
        assertEquals(BackupPhase.Idle, s.phase.value)
    }

    @Test fun restoreAsksFirstThenRestoresAndClosesOnce() = runTest {
        val s = state()
        plan = { restorePlan(add = 12, replace = 3, shopping = 2) }
        result = { RestoreResult(12, 3, 1, shoppingLines = 2) }
        s.restore()
        assertEquals(12, assertIs<BackupPhase.Confirming>(s.phase.value).plan.add.size)
        assertEquals(0, restored)
        assertEquals(0, backup.closed)
        s.confirm()
        s.confirm()
        assertEquals("Added 12 recipes and updated 3. Brought back 2 shopping list lines. 1 image was missing from the backup.", s.message)
        assertEquals(1, restored)
        assertEquals(1, backup.closed)
    }

    @Test fun cancellingTheConfirmationRestoresNothing() = runTest {
        val s = state()
        s.restore()
        s.cancel()
        assertEquals(BackupPhase.Idle, s.phase.value)
        assertEquals(0, restored)
        assertEquals(1, backup.closed)
    }

    @Test fun cancellingThePickerSaysNothing() = runTest {
        val s = state()
        files.next = null
        s.restore()
        assertEquals(BackupPhase.Idle, s.phase.value)
    }

    @Test fun categoryCorrectionsAloneAreWorthRestoring() = runTest {
        val s = state()
        plan = { restorePlan(unchanged = 4).copy(corrections = 1) }
        result = { RestoreResult(0, 0, 0, corrections = 1) }
        s.restore()
        assertEquals("Updates 1 shopping category. 4 stay as they are.", describePlan(assertIs<BackupPhase.Confirming>(s.phase.value).plan))
        s.confirm()
        assertEquals("Updated 1 shopping category.", s.message)
    }

    @Test fun nothingToRestoreIsSaidWithoutAsking() = runTest {
        val s = state()
        plan = { restorePlan(unchanged = 4) }
        s.restore()
        assertEquals("Nothing to restore: this device already has everything in this backup.", s.message)
        assertEquals(1, backup.closed)
    }

    @Test fun shoppingLinesAloneAreWorthAsking() = runTest {
        val s = state()
        plan = { restorePlan(shopping = 1) }
        s.restore()
        assertIs<BackupPhase.Confirming>(s.phase.value)
    }

    @Test fun aBadFileShowsWhyAndIsClosed() = runTest {
        val s = state()
        plan = { throw BackupException("This backup was made by a newer version of the app.") }
        s.restore()
        assertEquals("This backup was made by a newer version of the app.", s.failure)
        assertEquals(1, backup.closed)
        plan = { error("boom") }
        s.restore()
        assertEquals("The backup could not be opened.", s.failure)
        assertEquals(2, backup.closed)
    }

    @Test fun aFailedRestoreShowsWhyAndIsClosed() = runTest {
        val s = state()
        result = { error("disk full") }
        s.restore()
        s.confirm()
        assertEquals("The backup could not be restored.", s.failure)
        assertEquals(1, backup.closed)
    }

    @Test fun theScopeEndingWhileAskingClosesTheBackup() = runTest {
        val s = state()
        s.restore()
        scope.cancel()
        assertEquals(1, backup.closed)
        assertEquals(0, restored)
    }

    @Test fun tapsAreIgnoredWhileBusy() = runTest {
        val s = state()
        s.restore()
        s.restore()
        s.save()
        assertEquals(1, files.picks)
        assertEquals(null, files.suggested)
        assertIs<BackupPhase.Confirming>(s.phase.value)
    }

    @Test fun planIsDescribedInWords() {
        assertEquals(
            "Adds 12 recipes. Replaces 3 with newer versions from the backup. 40 stay as they are.",
            describePlan(restorePlan(add = 12, replace = 3, unchanged = 40)),
        )
        assertEquals("Adds 1 recipe. 1 stays as it is.", describePlan(restorePlan(add = 1, unchanged = 1)))
        assertEquals("Replaces 1 recipe with a newer version from the backup.", describePlan(restorePlan(replace = 1)))
        assertEquals("Adds 2 recipes. Brings back 1 shopping list line.", describePlan(restorePlan(add = 2, shopping = 1)))
    }
}
