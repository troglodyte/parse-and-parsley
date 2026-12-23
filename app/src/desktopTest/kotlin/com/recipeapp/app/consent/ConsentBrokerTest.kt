package com.recipeapp.app.consent

import com.recipeapp.app.TestEnv
import com.recipeapp.core.importing.ConsentAnswer
import com.recipeapp.core.importing.ConsentPolicy
import com.recipeapp.core.importing.ConsentQuestion
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceUntilIdle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ConsentBrokerTest {
    @Test fun asksThenAllowOnceProceeds() = runTest {
        val env = TestEnv()
        val broker = ConsentBroker(ConsentPolicy(env.repo, env.clock))
        val r = async(start = CoroutineStart.UNDISPATCHED) { broker.ask() }
        assertEquals(ConsentQuestion.AskThisTime, broker.pending.value)
        broker.answer(ConsentAnswer.ALLOW_ONCE)
        assertTrue(r.await())
        assertNull(broker.pending.value)
        assertNull(ConsentPolicy(env.repo, env.clock).automaticUntil())
    }

    @Test fun denyAndCancelWithdrawTheQuestion() = runTest {
        val env = TestEnv()
        val broker = ConsentBroker(ConsentPolicy(env.repo, env.clock))
        val a = async(start = CoroutineStart.UNDISPATCHED) { broker.ask() }
        broker.answer(ConsentAnswer.DENY)
        assertFalse(a.await())
        val b = async(start = CoroutineStart.UNDISPATCHED) { broker.ask() }
        assertEquals(ConsentQuestion.AskThisTime, broker.pending.value)
        b.cancel(); advanceUntilIdle()
        assertNull(broker.pending.value)
    }

    @Test fun allowAutomaticallyThenNoQuestionUntilExpiryThenKeepQuestion() = runTest {
        val env = TestEnv()
        val policy = ConsentPolicy(env.repo, env.clock)
        val broker = ConsentBroker(policy)
        val a = async(start = CoroutineStart.UNDISPATCHED) { broker.ask() }
        broker.answer(ConsentAnswer.ALLOW_AUTOMATICALLY)
        assertTrue(a.await())
        assertTrue(broker.ask()) // automatic: no dialog, would hang otherwise
        env.clock.now += ConsentPolicy.PERIOD_MS
        val b = async(start = CoroutineStart.UNDISPATCHED) { broker.ask() }
        assertTrue(broker.pending.value is ConsentQuestion.KeepAutomatic)
        broker.answer(ConsentAnswer.KEEP)
        assertTrue(b.await())
    }

    @Test fun answerWithNothingPendingIsIgnored() {
        val env = TestEnv()
        ConsentBroker(ConsentPolicy(env.repo, env.clock)).answer(ConsentAnswer.KEEP)
    }
}
