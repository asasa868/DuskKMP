package io.github.asasa868.dusk.state

import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import io.github.asasa868.dusk.core.DuskLifecycleException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 在实际并行线程中验证非交换操作的串行提交，不仅累加一个计数。 */
class StateConcurrencyTest {
    @Test
    fun senderQueuedDuringCloseFailsAndCannotCommitAfterClose() = runBlocking {
        val dispatcher = Executors.newFixedThreadPool(4).asCoroutineDispatcher()
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val entered = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val store = StateStore(0, scope, Reducer<Int, Int, Nothing> { state, action ->
            if (action == 1) { entered.complete(Unit); check(release.await(5, java.util.concurrent.TimeUnit.SECONDS)) }
            StoreUpdate(state + action)
        })
        try {
            withTimeout(5_000) {
                val accepted = async(dispatcher) { store.dispatch(1) }
                entered.await()
                val closing = async(start = CoroutineStart.UNDISPATCHED) { store.close() }
                val rejected = async(start = CoroutineStart.UNDISPATCHED) { runCatching { store.dispatch(2) }.exceptionOrNull() }

                release.countDown()
                accepted.await()
                closing.await()

                assertIs<DuskLifecycleException>(rejected.await())
                assertEquals(1, store.state.value)
            }
        } finally {
            release.countDown()
            store.close()
            scope.coroutineContext[Job]!!.cancel()
            dispatcher.close()
        }
    }

    @Test
    fun hundredParallelActionsCommitEveryUniqueActionOnce() = runBlocking {
        val executor = Executors.newFixedThreadPool(4)
        val dispatcher = executor.asCoroutineDispatcher()
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val store = StateStore(emptyList<Int>(), scope, Reducer<List<Int>, Int, Nothing> { state, action ->
            StoreUpdate(state + action)
        })
        try {
            val barrier = CompletableDeferred<Unit>()
            val jobs = List(100) { index -> async(dispatcher) { barrier.await(); store.dispatch(index) } }

            barrier.complete(Unit)
            jobs.awaitAll()

            assertEquals((0..99).toList(), store.state.value.sorted())
            assertEquals(100, store.state.value.size)
        } finally {
            store.close()
            scope.coroutineContext[Job]!!.cancel()
            dispatcher.close()
        }
        assertTrue(executor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS))
    }
}
