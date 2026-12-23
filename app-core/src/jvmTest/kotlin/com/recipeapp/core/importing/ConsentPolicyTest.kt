package com.recipeapp.core.importing

import com.recipeapp.core.Env
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConsentPolicyTest {
    private val env = Env()
    private val policy = ConsentPolicy(env.repo, env.clock)
    private val day = 24L * 60 * 60 * 1000
    private val asked = mutableListOf<ConsentQuestion>()
    private fun answering(vararg answers: ConsentAnswer): suspend (ConsentQuestion) -> ConsentAnswer {
        val queue = answers.toMutableList()
        return { q -> asked += q; queue.removeAt(0) }
    }

    @Test fun defaultAsksEveryTime() = runTest {
        assertNull(policy.automaticUntil())
        assertTrue(policy.decide(answering(ConsentAnswer.ALLOW_ONCE)))
        assertFalse(policy.decide(answering(ConsentAnswer.DENY)))
        assertTrue(policy.decide(answering(ConsentAnswer.ALLOW_ONCE)))
        assertEquals(3, asked.size)
        assertNull(policy.automaticUntil())
    }

    @Test fun allowAutomaticallyTurnsItOnFor30Days() = runTest {
        env.clock.now = 5_000
        assertTrue(policy.decide(answering(ConsentAnswer.ALLOW_AUTOMATICALLY)))
        assertEquals(5_000 + 30 * day, policy.automaticUntil())
        asked.clear()
        env.clock.now = 5_000 + 30 * day - 1
        assertTrue(policy.decide(answering()))
        assertTrue(asked.isEmpty())
    }

    @Test fun exactlyAtThirtyDaysItIsExpiredAndAsksToKeep() = runTest {
        env.clock.now = 5_000
        policy.setAutomatic(true)
        env.clock.now = 5_000 + 30 * day
        assertTrue(policy.decide(answering(ConsentAnswer.KEEP)))
        assertEquals(listOf<ConsentQuestion>(ConsentQuestion.KeepAutomatic(5_000 + 30 * day)), asked)
    }

    @Test fun keepRestartsTheThirtyDays() = runTest {
        env.clock.now = 0
        policy.setAutomatic(true)
        env.clock.now = 31 * day
        policy.decide(answering(ConsentAnswer.KEEP))
        assertEquals(61 * day, policy.automaticUntil())
        asked.clear()
        env.clock.now = 60 * day
        assertTrue(policy.decide(answering()))
        assertTrue(asked.isEmpty())
    }

    @Test fun askEachTimeSwitchesOffAndThenAsksThisCall() = runTest {
        env.clock.now = 0
        policy.setAutomatic(true)
        env.clock.now = 40 * day
        assertFalse(policy.decide(answering(ConsentAnswer.ASK_EACH_TIME, ConsentAnswer.DENY)))
        assertEquals(listOf(ConsentQuestion.KeepAutomatic(30 * day), ConsentQuestion.AskThisTime), asked)
        assertNull(policy.automaticUntil())
        asked.clear()
        assertTrue(policy.decide(answering(ConsentAnswer.ALLOW_ONCE)))
        assertEquals(listOf<ConsentQuestion>(ConsentQuestion.AskThisTime), asked)
    }

    @Test fun mismatchedAnswerIsADenial() = runTest {
        assertFalse(policy.decide(answering(ConsentAnswer.KEEP)))
    }

    @Test fun settingSurvivesANewPolicyOnTheSameRepository() = runTest {
        policy.setAutomatic(true)
        assertTrue(ConsentPolicy(env.repo, env.clock).decide(answering()))
        policy.setAutomatic(false)
        assertNull(policy.automaticUntil())
    }
}
