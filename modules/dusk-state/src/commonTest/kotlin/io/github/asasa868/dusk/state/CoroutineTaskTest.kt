package io.github.asasa868.dusk.state

import io.github.asasa868.dusk.core.DuskFailure

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class CoroutineTaskTest {
    @Test
    fun taskPublishesLoadingThenSuccess() = runTest {
        val task = CoroutineTask<Int, Int>(parentScope = backgroundScope, execute = { input ->
            delay(10)
            input * 2
        })

        task.start(4)

        assertEquals(LoadState.Loading, task.state.value)
        advanceTimeBy(10)
        runCurrent()
        assertEquals(LoadState.Success(8), task.state.value)
        task.close()
    }

    @Test
    fun failureUsesMappedMessageWithoutExposingException() = runTest {
        val task = CoroutineTask<Unit, String>(
            parentScope = backgroundScope,
            execute = { error("private detail") },
            mapFailure = { DuskFailure("请求失败，请重试", "request_failed") },
        )

        task.start(Unit)
        runCurrent()

        assertEquals(LoadState.Failure(DuskFailure("请求失败，请重试", "request_failed")), task.state.value)
        task.close()
    }

    @Test
    fun cancellationPublishesCancelledState() = runTest {
        val started = CompletableDeferred<Unit>()
        val task = CoroutineTask<Unit, Unit>(parentScope = backgroundScope, execute = {
            started.complete(Unit)
            awaitCancellation()
        })
        val request = task.start(Unit)
        runCurrent()
        started.await()

        task.cancel()
        runCurrent()

        assertEquals(LoadState.Cancelled, task.state.value)
        assertEquals(true, request.isCancelled)
        task.close()
    }

    @Test
    fun newerRequestCancelsOlderResult() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        val task = CoroutineTask<Int, Int>(parentScope = backgroundScope, execute = { input ->
            if (input == 1) {
                firstStarted.complete(Unit)
                awaitCancellation()
            }
            input * 10
        })

        task.start(1)
        runCurrent()
        firstStarted.await()
        task.start(2)
        runCurrent()

        assertEquals(LoadState.Success(20), task.state.value)
        task.close()
    }

    @Test
    fun parentCancellationPublishesCancelledState() = runTest {
        val parent = SupervisorJob()
        val scope = CoroutineScope(parent + StandardTestDispatcher(testScheduler))
        val task = CoroutineTask<Unit, Unit>(parentScope = scope, execute = { awaitCancellation() })
        task.start(Unit)
        runCurrent()
        parent.cancel()
        runCurrent()

        assertEquals(LoadState.Cancelled, task.state.value)
    }

    @Test
    fun closeRejectsNewRequests() = runTest {
        val task = CoroutineTask<Unit, Unit>(parentScope = backgroundScope, execute = {})
        task.close()

        assertFailsWith<IllegalStateException> { task.start(Unit) }
        assertEquals(LoadState.Cancelled, task.state.value)
    }

    @Test
    fun failureMapperCrashUsesSafeFallback() = runTest {
        val task = CoroutineTask<Unit, Unit>(
            parentScope = backgroundScope,
            execute = { error("private detail") },
            mapFailure = { error("mapper detail") },
        )
        task.start(Unit)
        runCurrent()

        assertEquals(LoadState.Failure(DuskFailure("任务执行失败")), task.state.value)
        task.close()
    }
}
