package com.recipeapp.app.settings

import com.recipeapp.core.data.Clock
import com.recipeapp.core.importing.ConsentPolicy
import com.recipeapp.core.importing.KeyTestResult
import com.recipeapp.core.importing.KeyVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * The Settings screen: the Gemini key (enter, test, remove), "use cloud AI without asking" and on-device AI status.
 * The key is only ever passed to the vault and the tester; it is never stored here, logged, or put in a message.
 * [testKey] takes the typed key (blank = test the saved one).
 */
class SettingsState(
    private val vault: KeyVault,
    private val tester: suspend (String) -> KeyTestResult,
    private val consent: ConsentPolicy,
    private val clock: Clock,
    val onDeviceAvailable: Boolean,
    private val scope: CoroutineScope,
) {
    /** False on desktop, where the key comes from an environment variable. */
    val canEdit: Boolean = vault.canEdit

    /** Walkthrough step 3 depends on whether the key can be typed into the app. */
    val walkthroughStep3: String = if (canEdit) "3. Copy the key and paste it above, then press Test key."
    else "3. Copy the key, set it as the GEMINI_API_KEY environment variable, restart the app, then press Test key."

    private val _hasKey = MutableStateFlow(vault.hasKey())
    val hasKey: StateFlow<Boolean> = _hasKey

    private val _message = MutableStateFlow<String?>(null)
    /** Result of the last save or remove, in plain words. */
    val message: StateFlow<String?> = _message

    private val _testResult = MutableStateFlow<String?>(null)
    val testResult: StateFlow<String?> = _testResult
    private val _testing = MutableStateFlow(false)
    val testing: StateFlow<Boolean> = _testing

    private val _until = MutableStateFlow<Long?>(null)
    /** When "use without asking" ends, or null when it is off or already over. */
    val automaticUntil: StateFlow<Long?> = _until
    private val _automatic = MutableStateFlow(false)
    val automatic: StateFlow<Boolean> = _automatic

    init { refresh() }

    /** Re-reads the consent setting (it may have expired, or been changed from the consent dialog). */
    fun refresh() {
        val until = consent.automaticUntil()?.takeIf { clock.nowMillis() < it }
        _until.value = until
        _automatic.value = until != null
        _hasKey.value = vault.hasKey()
    }

    fun saveKey(key: String) {
        if (key.isBlank()) { _message.value = "Paste your key first."; return }
        try {
            vault.save(key)
            _message.value = "Key saved."
        } catch (e: UnsupportedOperationException) {
            _message.value = "This device's key can't be changed here."
        } catch (e: Exception) {
            _message.value = "The key could not be saved."
        }
        _testResult.value = null
        _hasKey.value = vault.hasKey()
    }

    fun removeKey() {
        try {
            vault.clear()
            _message.value = "Key removed."
        } catch (e: UnsupportedOperationException) {
            _message.value = "This device's key can't be changed here."
        } catch (e: Exception) {
            _message.value = "The key could not be removed."
        }
        _testResult.value = null
        _hasKey.value = vault.hasKey()
    }

    fun testKey(typed: String) {
        val key = typed.trim().ifEmpty { vault.apiKey() }
        if (key == null) { _testResult.value = "Enter a key to test."; return }
        if (_testing.value) return
        _testing.value = true
        _testResult.value = null
        scope.launch {
            try {
                _testResult.value = tester(key).message
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _testResult.value = KeyTestResult.Other(null).message
            } finally { _testing.value = false }
        }
    }

    fun setAutomatic(on: Boolean) { consent.setAutomatic(on); refresh() }
}
