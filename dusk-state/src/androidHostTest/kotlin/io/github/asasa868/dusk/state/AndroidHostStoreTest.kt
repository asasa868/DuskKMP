package io.github.asasa868.dusk.state

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class AndroidHostStoreTest {
    @Test
    fun androidHostTargetRunsSharedReducerContract() = runTest {
        val store = StateStore(2, backgroundScope, Reducer<Int, Int, Nothing> { state, action ->
            StoreUpdate(state + action)
        })

        store.dispatch(5)

        assertEquals(7, store.state.value)
        store.close()
    }
}
