@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.asasa868.dusk.state

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 固定有界临时事件、并发归约以及旧任务回写的边界。 */
class StateBoundaryTest {
    @Test
    fun oneHundredConcurrentActionsCommitWithoutLostUpdates() = runTest {
        val store = StateStore(0, backgroundScope, Reducer<Int, Int, Nothing> { state, action -> StoreUpdate(state + action) })

        List(100) { async { store.dispatch(1) } }.awaitAll()

        assertEquals(100, store.state.value)
        store.close()
    }

    @Test
    fun eventsWithNoSubscribersAreNotReplayed() = runTest {
        val store = StateStore(0, backgroundScope, Reducer<Int, Int, Int> { state, action -> StoreUpdate(state + action, listOf(action)) })
        store.dispatch(1)
        runCurrent()
        val events = mutableListOf<Int>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.effects.collect { events += it } }

        store.dispatch(2)
        runCurrent()

        assertEquals(listOf(2), events)
        store.close()
    }

    @Test
    fun slowSubscriberDropsOldestEventsAndCannotBlockClose() = runTest {
        val blocked = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val received = mutableListOf<Int>()
        val store = StateStore(0, backgroundScope, Reducer<Int, Int, Int> { state, action -> StoreUpdate(state + action, listOf(action)) }, effectBufferCapacity = 2)
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            store.effects.collect {
                received += it
                if (it == 1) { blocked.complete(Unit); release.await() }
            }
        }
        store.dispatch(1)
        runCurrent()
        blocked.await()

        withTimeout(1_000) {
            (2..10).forEach { store.dispatch(it) }
            store.close()
        }
        release.complete(Unit)
        runCurrent()

        assertEquals(listOf(1), received)
        assertTrue(store.droppedEffects.value >= 7)
        assertEquals(55, store.state.value)
        collector.cancel()
    }

    @Test
    fun invalidCapacityIsRejectedBeforeUse() = runTest {
        assertFailsWith<IllegalArgumentException> {
            StateStore(0, backgroundScope, Reducer<Int, Int, Nothing> { state, action -> StoreUpdate(state + action) }, effectBufferCapacity = 0)
        }
    }

    @Test
    fun closeAndDispatchRaceNeverChangesStateAfterCloseReturns() = runTest {
        val store = StateStore(0, backgroundScope, Reducer<Int, Int, Nothing> { state, action -> StoreUpdate(state + action) })
        val actions = List(100) { async { runCatching { store.dispatch(1) } } }
        store.close()
        val closedState = store.state.value

        actions.awaitAll()

        assertEquals(closedState, store.state.value)
        assertFailsWith<IllegalStateException> { store.dispatch(1) }
    }

    @Test
    fun uncooperativeOldRequestCannotOverwriteNewSuccess() = runTest {
        val firstStarted = CompletableDeferred<Unit>()
        val oldReturn = CompletableDeferred<Unit>()
        val task = CoroutineTask<Int, Int>(backgroundScope, execute = { value ->
            if (value == 1) withContext(NonCancellable) { firstStarted.complete(Unit); oldReturn.await() }
            value
        })
        task.start(1)
        runCurrent()
        firstStarted.await()

        task.start(2)
        runCurrent()
        oldReturn.complete(Unit)
        runCurrent()

        assertEquals(LoadState.Success(2), task.state.value)
        task.close()
    }

    @Test
    fun closeRejectsNewStartsAndSuppressesUncooperativeCompletion() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val task = CoroutineTask<Unit, Int>(backgroundScope, execute = {
            withContext(NonCancellable) { started.complete(Unit); release.await() }
            10
        })
        task.start(Unit)
        runCurrent()
        started.await()

        task.close()
        release.complete(Unit)
        runCurrent()

        assertEquals(LoadState.Cancelled, task.state.value)
        assertFailsWith<IllegalStateException> { task.start(Unit) }
    }

    @Test
    fun racingStartsAndCancellationsCannotPublishAfterClose() = runTest {
        val task = CoroutineTask<Int, Int>(backgroundScope, execute = { awaitCancellation() })
        List(50) { index -> async { if (index % 2 == 0) task.start(index) else task.cancel() } }.awaitAll()

        task.close()
        runCurrent()

        assertEquals(LoadState.Cancelled, task.state.value)
        assertFailsWith<IllegalStateException> { task.start(99) }
    }
}
