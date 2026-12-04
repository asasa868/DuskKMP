@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.asasa868.dusk.state

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StateStoreTest {
    @Test
    fun dispatchPublishesNewStateAndEffect() = runTest {
        val store = StateStore(0, backgroundScope, Reducer<Int, Int, Int> { state, action ->
            StoreUpdate(state + action, listOf(state + action))
        })
        val received = mutableListOf<Int>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            store.effects.collect(received::add)
        }

        store.dispatch(3)
        runCurrent()

        assertEquals(3, store.state.value)
        assertEquals(listOf(3), received)
        store.close()
    }

    @Test
    fun reducerFailureLeavesStateUnchanged() = runTest {
        val store = StateStore(4, backgroundScope, Reducer<Int, String, String> { _, _ ->
            error("reducer failure")
        })

        assertFailsWith<IllegalStateException> { store.dispatch("invalid") }

        assertEquals(4, store.state.value)
        store.close()
    }

    @Test
    fun closeRejectsFurtherActions() = runTest {
        val store = StateStore(1, backgroundScope, Reducer<Int, Int, Nothing> { state, action ->
            StoreUpdate(state + action)
        })
        store.close()

        assertFailsWith<IllegalStateException> { store.dispatch(1) }
        assertEquals(1, store.state.value)
    }

    @Test
    fun parentCancellationStopsFurtherActions() = runTest {
        val parent = SupervisorJob()
        val scope = CoroutineScope(parent + UnconfinedTestDispatcher(testScheduler))
        val store = StateStore(0, scope, Reducer<Int, Int, Nothing> { state, action ->
            StoreUpdate(state + action)
        })
        parent.cancel()

        assertFailsWith<CancellationException> { store.dispatch(1) }
        assertEquals(0, store.state.value)
    }
}
