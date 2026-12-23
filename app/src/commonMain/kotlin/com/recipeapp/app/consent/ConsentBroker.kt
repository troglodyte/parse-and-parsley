package com.recipeapp.app.consent

import com.recipeapp.core.importing.ConsentAnswer
import com.recipeapp.core.importing.ConsentPolicy
import com.recipeapp.core.importing.ConsentQuestion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Connects [ConsentPolicy] (which decides) to the dialog (which asks). The import chain calls [ask] right before a
 * cloud call; the UI shows [pending] and calls [answer]. One question at a time; a cancelled import withdraws its question.
 */
class ConsentBroker(private val policy: ConsentPolicy) {
    private class Open(val question: ConsentQuestion, val reply: CompletableDeferred<ConsentAnswer>)

    private val open = MutableStateFlow<Open?>(null)
    private val turn = Mutex()

    private val _pending = MutableStateFlow<ConsentQuestion?>(null)
    /** The question the dialog should show, or null. */
    val pending: StateFlow<ConsentQuestion?> = _pending

    /** True if the cloud call may go ahead (decided by settings, or by the user's answer). */
    suspend fun ask(): Boolean = turn.withLock {
        policy.decide { question ->
            val reply = CompletableDeferred<ConsentAnswer>()
            open.value = Open(question, reply)
            _pending.value = question
            try {
                reply.await()
            } finally {
                open.value = null
                _pending.value = null
            }
        }
    }

    /** The user's answer to [pending]. Ignored when nothing is pending. */
    fun answer(answer: ConsentAnswer) { open.value?.reply?.complete(answer) }
}
