package io.github.asasa868.dusk.samples.compose

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.state.LoadState
import kotlin.test.Test
import kotlin.test.assertEquals

class DemoReducerTest {
    @Test
    fun loadPublishesLoadingAndRequestEffect() {
        val update = demoReducer.reduce(DemoState(), DemoAction.Load)

        assertEquals(LoadState.Loading, update.state.request)
        assertEquals(1, update.state.attempts)
        assertEquals(listOf(DemoEffect.RunRequest(fail = false)), update.effects)
    }

    @Test
    fun failureAndRetryKeepAttemptCountConsistent() {
        val failure = LoadState.Failure(DuskFailure("失败"))
        val failedState = DemoState(request = failure, attempts = 1)
        val update = demoReducer.reduce(failedState, DemoAction.Retry)

        assertEquals(LoadState.Loading, update.state.request)
        assertEquals(2, update.state.attempts)
        assertEquals(listOf(DemoEffect.RunRequest(fail = false)), update.effects)
    }

    @Test
    fun cancelPublishesCancelledStateAndCancellationEffect() {
        val update = demoReducer.reduce(DemoState(request = LoadState.Loading), DemoAction.Cancel)

        assertEquals(LoadState.Cancelled, update.state.request)
        assertEquals(listOf(DemoEffect.CancelRequest), update.effects)
    }
}
