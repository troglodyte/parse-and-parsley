package com.recipeapp.core.importing

import com.recipeapp.core.data.Clock
import com.recipeapp.core.data.RecipeRepository

/** What the UI asks the user before a cloud AI call. */
sealed interface ConsentQuestion {
    /** Default mode: may this one call go to the cloud? Valid answers: ALLOW_ONCE, ALLOW_AUTOMATICALLY, DENY. */
    data object AskThisTime : ConsentQuestion

    /** "Use without asking" ran out at [expiredAt]. Valid answers: KEEP (another 30 days), ASK_EACH_TIME. */
    data class KeepAutomatic(val expiredAt: Long) : ConsentQuestion
}

enum class ConsentAnswer { ALLOW_ONCE, ALLOW_AUTOMATICALLY, DENY, KEEP, ASK_EACH_TIME }

/**
 * Decides whether a cloud AI call may go ahead. Default is to ask every time. "Automatic" lasts until
 * `enabledAt + 30 days` (the instant itself counts as expired); after that the next call asks once whether to keep it.
 * The state is one setting: the time automatic mode was last enabled (absent = ask each time).
 */
class ConsentPolicy(private val repo: RecipeRepository, private val clock: Clock) {

    /** When automatic mode ends, or null if it is off. May be in the past (expired, not yet answered). */
    fun automaticUntil(): Long? = repo.getSetting(KEY)?.toLongOrNull()?.plus(PERIOD_MS)

    fun setAutomatic(enabled: Boolean) {
        if (enabled) repo.putSetting(KEY, clock.nowMillis().toString()) else repo.removeSetting(KEY)
    }

    /** Returns true if the cloud call may proceed. [prompt] shows the dialog and returns the user's answer. */
    suspend fun decide(prompt: suspend (ConsentQuestion) -> ConsentAnswer): Boolean {
        val until = automaticUntil()
        if (until != null) {
            if (clock.nowMillis() < until) return true
            when (prompt(ConsentQuestion.KeepAutomatic(until))) {
                ConsentAnswer.KEEP -> { setAutomatic(true); return true }
                // Anything else switches it off; this call is then asked like any other.
                else -> setAutomatic(false)
            }
        }
        return when (prompt(ConsentQuestion.AskThisTime)) {
            ConsentAnswer.ALLOW_ONCE -> true
            ConsentAnswer.ALLOW_AUTOMATICALLY -> { setAutomatic(true); true }
            else -> false
        }
    }

    companion object {
        const val KEY = "cloud_consent_auto_enabled_at"
        const val PERIOD_MS = 30L * 24 * 60 * 60 * 1000
    }
}
