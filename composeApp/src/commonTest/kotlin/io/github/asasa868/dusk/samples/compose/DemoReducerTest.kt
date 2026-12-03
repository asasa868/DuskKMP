package io.github.asasa868.dusk.samples.compose

import io.github.asasa868.dusk.core.AsyncState
import kotlin.test.Test
import kotlin.test.assertEquals

class DemoReducerTest {
    @Test
    fun loadPublishesLoadingAndRequestEffect() {
        val update = demoReducer.reduce(DemoState(), DemoAction.Load)

        assertEquals(AsyncState.Loading, update.state.request)
        assertEquals(1, update.state.attempts)
        assertEquals(listOf(DemoEffect.RunRequest(fail = false)), update.effects)
    }

    @Test
    fun failureAndRetryKeepAttemptCountConsistent() {
        val failure = AsyncState.Failure(io.github.asasa868.dusk.core.TaskFailure("失败"))
        val failedState = DemoState(request = failure, attempts = 1)
        val update = demoReducer.reduce(failedState, DemoAction.Retry)

        assertEquals(AsyncState.Loading, update.state.request)
        assertEquals(2, update.state.attempts)
        assertEquals(listOf(DemoEffect.RunRequest(fail = false)), update.effects)
    }

    @Test
    fun cancelPublishesCancelledStateAndCancellationEffect() {
        val update = demoReducer.reduce(DemoState(request = AsyncState.Loading), DemoAction.Cancel)

        assertEquals(AsyncState.Cancelled, update.state.request)
        assertEquals(listOf(DemoEffect.CancelRequest), update.effects)
    }
}
