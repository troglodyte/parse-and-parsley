package com.recipeapp.app.settings

import com.recipeapp.app.TestEnv
import com.recipeapp.core.importing.ConsentPolicy
import com.recipeapp.core.importing.KeyTestResult
import com.recipeapp.core.importing.KeyVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FakeVault(var key: String? = null, override val canEdit: Boolean = true) : KeyVault {
    override fun apiKey() = key
    override fun save(key: String) {
        if (!canEdit) throw UnsupportedOperationException("read only")
        require(key.isNotBlank()); this.key = key.trim()
    }
    override fun clear() { if (!canEdit) throw UnsupportedOperationException("read only"); key = null }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsStateTest {
    private val env = TestEnv()
    private val tested = mutableListOf<String>()
    private var result: KeyTestResult = KeyTestResult.Ok

    private fun kotlinx.coroutines.test.TestScope.state(vault: FakeVault, onDevice: Boolean = false) = SettingsState(
        vault, { tested += it; result }, ConsentPolicy(env.repo, env.clock), env.clock, onDevice, CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
    )

    @Test fun saveStoresTrimmedKeyAndReportsIt() = runTest {
        val vault = FakeVault(); val s = state(vault)
        assertFalse(s.hasKey.value)
        s.saveKey("  AIza-secret  ")
        assertEquals("AIza-secret", vault.key)
        assertTrue(s.hasKey.value)
        assertFalse(s.message.value.orEmpty().contains("secret"))
    }

    @Test fun walkthroughStep3MatchesWhetherKeyCanBeTyped() = runTest {
        assertTrue(state(FakeVault(canEdit = true)).walkthroughStep3.contains("paste it above"))
        val ro = state(FakeVault(canEdit = false)).walkthroughStep3
        assertTrue(ro.contains("GEMINI_API_KEY")); assertFalse(ro.contains("above"))
    }

    @Test fun blankKeyIsRejected() = runTest {
        val vault = FakeVault(); val s = state(vault)
        s.saveKey("   ")
        assertNull(vault.key); assertFalse(s.hasKey.value)
        assertTrue(s.message.value!!.isNotBlank())
    }

    @Test fun testUsesTypedKeyElseSavedKeyAndShowsResult() = runTest {
        val s = state(FakeVault("saved"))
        s.testKey("typed"); assertEquals("typed", tested.last())
        assertEquals(KeyTestResult.Ok.message, s.testResult.value)
        result = KeyTestResult.Invalid
        s.testKey(""); assertEquals("saved", tested.last())
        assertEquals(KeyTestResult.Invalid.message, s.testResult.value)
        assertFalse(s.testing.value)
    }

    @Test fun testWithNoKeyAsksForOne() = runTest {
        val s = state(FakeVault())
        s.testKey("")
        assertEquals(emptyList(), tested)
        assertTrue(s.testResult.value!!.contains("key", ignoreCase = true))
    }

    @Test fun removeClearsTheKeyAndResult() = runTest {
        val vault = FakeVault("k"); val s = state(vault)
        s.testKey(""); s.removeKey()
        assertNull(vault.key); assertFalse(s.hasKey.value); assertNull(s.testResult.value)
    }

    @Test fun readOnlyVaultCannotEditAndNeverThrows() = runTest {
        val vault = FakeVault("env-key", canEdit = false); val s = state(vault)
        assertFalse(s.canEdit); assertTrue(s.hasKey.value)
        s.saveKey("x"); s.removeKey()
        assertEquals("env-key", vault.key); assertTrue(s.hasKey.value)
        assertTrue(s.message.value!!.isNotBlank())
    }

    @Test fun consentToggleSetsAndClearsExpiry() = runTest {
        val s = state(FakeVault())
        assertFalse(s.automatic.value); assertNull(s.automaticUntil.value)
        s.setAutomatic(true)
        assertTrue(s.automatic.value)
        assertEquals(env.clock.now + ConsentPolicy.PERIOD_MS, s.automaticUntil.value)
        s.setAutomatic(false)
        assertFalse(s.automatic.value); assertNull(s.automaticUntil.value)
    }

    @Test fun expiredAutomaticModeShowsAsOff() = runTest {
        val s = state(FakeVault())
        s.setAutomatic(true)
        env.clock.now += ConsentPolicy.PERIOD_MS
        s.refresh()
        assertFalse(s.automatic.value)
    }

    @Test fun onDeviceStatusIsPassedThrough() = runTest {
        assertTrue(state(FakeVault(), onDevice = true).onDeviceAvailable)
        assertFalse(state(FakeVault()).onDeviceAvailable)
    }
}
