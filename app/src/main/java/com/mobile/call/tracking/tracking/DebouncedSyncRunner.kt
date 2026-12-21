package com.mobile.call.tracking.tracking

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Debounces rapid bursts of events (such as consecutive ContentObserver callbacks
 * during a call wrap-up) and ensures [action] never executes concurrently.
 */
class DebouncedSyncRunner(
    private val scope: CoroutineScope,
    private val debounceDelayMs: Long = DEFAULT_DEBOUNCE_MS,
    private val action: suspend () -> Unit
) {
    private val scheduleLock = Any()
    private val executionMutex = Mutex()
    private var pendingJob: Job? = null

    fun trigger() {
        synchronized(scheduleLock) {
            pendingJob?.cancel()
            pendingJob = scope.launch {
                delay(debounceDelayMs)
                executionMutex.withLock {
                    action()
                }
            }
        }
    }

    fun cancelPending() {
        synchronized(scheduleLock) {
            pendingJob?.cancel()
            pendingJob = null
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 1_500L
    }
}
