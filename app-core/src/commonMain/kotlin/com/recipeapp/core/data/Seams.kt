package com.recipeapp.core.data

import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Epoch milliseconds. Injected so tests control time. */
fun interface Clock {
    fun nowMillis(): Long
}

/** Makes record ids. Injected so tests get predictable ids. */
fun interface IdGenerator {
    fun newId(): String
}

object SystemClock : Clock {
    override fun nowMillis(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()
}

object UuidGenerator : IdGenerator {
    @OptIn(ExperimentalUuidApi::class)
    override fun newId(): String = Uuid.random().toString()
}
