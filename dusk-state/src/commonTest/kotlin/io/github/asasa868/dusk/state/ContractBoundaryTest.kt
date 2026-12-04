@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.asasa868.dusk.state

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.core.DuskEnvironment
import io.github.asasa868.dusk.core.DuskDispatchers
import io.github.asasa868.dusk.core.DuskLifecycleException
import io.github.asasa868.dusk.core.FailureCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 针对冻结契约逐项断言，不以时间护栏代替顺序和终态。 */
class ContractBoundaryTest {
    @Test
    fun runtimeCloseOnlyStopsItsOwnStoreAndBorrowedDispatcherRemainsUsable() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val environment = DuskEnvironment(dispatchers = DuskDispatchers(dispatcher))
        val first = Dusk.create(environment)
        val second = Dusk.create(environment)
        val reducer = Reducer<Int, Int, Nothing> { state, action -> StoreUpdate(state + action) }
        val firstStore = StateStore(0, first.scope, reducer)
        val secondStore = StateStore(0, second.scope, reducer)
        firstStore.dispatch(1)
        secondStore.dispatch(2)

        first.close()
        first.close()
        secondStore.dispatch(3)

        assertEquals(1, firstStore.state.value)
        assertEquals(5, secondStore.state.value)
        assertFailsWith<CancellationException> { firstStore.dispatch(9) }
        assertTrue(second.scope.coroutineContext[Job]!!.isActive)
        var dispatched = false
        val job = launch(dispatcher) { dispatched = true }
        runCurrent()
        job.join()
        assertTrue(dispatched)
        firstStore.close()
        secondStore.close()
        second.close()
    }

    @Test
    fun multipleEffectsAndCollectorReentryKeepCommittedOrder() = runTest {
        val store = StateStore(0, backgroundScope, Reducer<Int, Int, Int> { state, action ->
            StoreUpdate(state + action, if (action == 1) listOf(1, 2, 3) else listOf(action))
        })
        val received = mutableListOf<Int>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            store.effects.take(4).collect { effect ->
                received += effect
                if (effect == 1) store.dispatch(10)
            }
        }

        withTimeout(1_000) { store.dispatch(1); collector.join() }

        assertEquals(listOf(1, 2, 3, 10), received)
        assertEquals(11, store.state.value)
        store.close()
    }

    @Test
    fun fullChannelDropsOldestWithExactCounterAndPreservesState() = runTest {
        val blocked = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val received = mutableListOf<Int>()
        val store = StateStore(0, backgroundScope, Reducer<Int, Int, Int> { state, action ->
            StoreUpdate(state + action, listOf(action))
        }, effectBufferCapacity = 2)
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            store.effects.collect { received += it; if (it == 1) { blocked.complete(Unit); release.await() } }
        }
        store.dispatch(1)
        runCurrent()
        blocked.await()
        store.dispatch(2)
        runCurrent()

        (3..10).forEach { store.dispatch(it) }

        assertEquals(6L, store.droppedEffects.value)
        assertEquals(55, store.state.value)
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf(1, 2, 9, 10), received)
        store.close()
        collector.cancel()
    }

    @Test
    fun callerCancelledAfterCommitCannotRollBackStateOrStopPump() = runTest {
        lateinit var caller: Job
        val store = StateStore(0, backgroundScope, Reducer<Int, Int, Int> { state, action ->
            caller.cancel()
            StoreUpdate(state + action, listOf(action))
        })
        val effects = mutableListOf<Int>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.effects.collect { effects += it } }
        caller = launch(start = CoroutineStart.LAZY) { store.dispatch(7) }

        caller.start()
        runCurrent()

        assertTrue(caller.isCancelled)
        assertEquals(7, store.state.value)
        assertEquals(listOf(7), effects)
        store.close()
        assertFailsWith<DuskLifecycleException> { store.dispatch(1) }
        runCurrent()
        assertEquals(listOf(7), effects)
    }

    @Test
    fun defaultCapacityIsExactlySixtyFourAndShutdownDiscardsPendingEffects() = runTest {
        val store = StateStore(0, backgroundScope, Reducer<Int, Unit, Int> { state, _ ->
            StoreUpdate(state + 1, (1..65).toList())
        })

        store.dispatch(Unit)

        assertEquals(1L, store.droppedEffects.value)
        store.close()
        assertEquals(65L, store.droppedEffects.value)
        assertEquals(1, store.state.value)
        assertFailsWith<DuskLifecycleException> { store.dispatch(Unit) }
    }

    @Test
    fun parentCancelledBeforeExecutionPublishesCancelledAndDoesNotExecute() = runTest {
        val parent = SupervisorJob()
        var executions = 0
        val task = CoroutineTask<Unit, Unit>(CoroutineScope(parent + StandardTestDispatcher(testScheduler)), execute = { executions++ })
        val job = task.start(Unit)

        parent.cancel()
        runCurrent()

        assertEquals(0, executions)
        assertTrue(job.isCancelled)
        assertEquals(LoadState.Cancelled, task.state.value)
        task.close()
    }

    @Test
    fun returnedJobCancelledBeforeExecutionDoesNotInvokeBusinessCode() = runTest {
        var executions = 0
        val task = CoroutineTask<Unit, Unit>(backgroundScope, execute = { executions++ })
        val job = task.start(Unit)

        job.cancel()
        runCurrent()

        assertEquals(0, executions)
        assertTrue(job.isCancelled)
        assertEquals(LoadState.Cancelled, task.state.value)
        task.close()
    }

    @Test
    fun mapperCancellationRemainsCancellationWithoutFallbackFailure() = runTest {
        val task = CoroutineTask<Unit, Unit>(backgroundScope, execute = { error("内部凭据") }, mapFailure = {
            throw CancellationException("映射取消")
        })

        val job = task.start(Unit)
        runCurrent()

        assertTrue(job.isCancelled)
        assertEquals(LoadState.Cancelled, task.state.value)
        task.close()
    }

    @Test
    fun frameworkDeadlineMapsToTimeoutButUserCancellationDoesNot() = runTest {
        val task = CoroutineTask<Unit, Unit>(backgroundScope, execute = { awaitCancellation() }, timeoutMillis = 10)
        task.start(Unit)
        runCurrent()

        advanceTimeBy(10)
        runCurrent()

        assertEquals(LoadState.Failure(DuskFailure("任务执行超时", "task_timeout", FailureCategory.TIMEOUT)), task.state.value)
        val cancelled = task.start(Unit)
        cancelled.cancel()
        runCurrent()
        assertEquals(LoadState.Cancelled, task.state.value)
        task.close()
        assertFailsWith<IllegalArgumentException> { CoroutineTask<Unit, Unit>(backgroundScope, execute = {}, timeoutMillis = 0) }
    }
}
