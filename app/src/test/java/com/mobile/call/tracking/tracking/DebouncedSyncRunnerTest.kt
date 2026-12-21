package com.mobile.call.tracking.tracking

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DebouncedSyncRunnerTest {

    @Test
    fun coalescesRapidTriggersIntoSingleExecution() = runTest {
        var executions = 0
        val runner = DebouncedSyncRunner(
            scope = this,
            debounceDelayMs = 1_500L
        ) {
            executions++
        }

        runner.trigger()
        advanceTimeBy(500L)
        runner.trigger()
        advanceTimeBy(500L)
        runner.trigger()

        advanceTimeBy(1_499L)
        assertEquals(0, executions)

        advanceUntilIdle()
        assertEquals(1, executions)
    }

    @Test
    fun cancelPendingPreventsScheduledExecution() = runTest {
        var executions = 0
        val runner = DebouncedSyncRunner(
            scope = this,
            debounceDelayMs = 1_500L
        ) {
            executions++
        }

        runner.trigger()
        advanceTimeBy(1_000L)
        runner.cancelPending()
        advanceUntilIdle()

        assertEquals(0, executions)
    }
}
