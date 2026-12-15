@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.asasa868.dusk.state

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

/** 固定重入事件与启动后立即取消的回归条件。 */
class AlphaRegressionTest {
    @Test
    fun effectCollectorCanDispatchAnotherActionWithoutDeadlock() = runTest {
        val store = StateStore(0, backgroundScope, Reducer<Int, Int, Int> { state, action ->
            StoreUpdate(state + action, listOf(action))
        })
        val received = mutableListOf<Int>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            store.effects.take(2).collect { effect ->
                received += effect
                if (effect == 1) store.dispatch(2)
            }
        }

        withTimeout(1_000) {
            store.dispatch(1)
            collector.join()
        }

        assertEquals(3, store.state.value)
        assertEquals(listOf(1, 2), received)
        store.close()
    }

    @Test
    fun cancellingReturnedJobBeforeSchedulingPublishesCancelled() = runTest {
        val task = CoroutineTask<Unit, Unit>(backgroundScope, execute = { awaitCancellation() })

        task.start(Unit).cancel()
        runCurrent()

        assertEquals(LoadState.Cancelled, task.state.value)
        task.close()
    }
}
