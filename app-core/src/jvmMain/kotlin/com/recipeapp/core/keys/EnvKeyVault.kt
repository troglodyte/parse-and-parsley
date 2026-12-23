package com.recipeapp.core.keys

import com.recipeapp.core.importing.KeyVault

/** Desktop dev vault: read-only, from `GEMINI_API_KEY`. The key is never written anywhere. */
class EnvKeyVault(private val env: (String) -> String? = System::getenv) : KeyVault {
    override fun apiKey(): String? = env(VAR)?.trim()?.takeIf { it.isNotEmpty() }

    override val canEdit: Boolean get() = false

    override fun save(key: String): Nothing = throw UnsupportedOperationException(MESSAGE)

    override fun clear(): Nothing = throw UnsupportedOperationException(MESSAGE)

    override fun toString() = "EnvKeyVault(redacted)"

    private companion object {
        const val VAR = "GEMINI_API_KEY"
        const val MESSAGE = "On desktop the key comes from the GEMINI_API_KEY environment variable. Set it there and restart."
    }
}
