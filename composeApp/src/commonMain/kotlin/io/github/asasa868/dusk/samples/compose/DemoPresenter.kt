package io.github.asasa868.dusk.samples.compose

import io.github.asasa868.dusk.core.AsyncState
import io.github.asasa868.dusk.core.CoroutineTask
import io.github.asasa868.dusk.core.Reducer
import io.github.asasa868.dusk.core.StateStore
import io.github.asasa868.dusk.core.StoreUpdate
import io.github.asasa868.dusk.core.TaskFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

internal data class Profile(val name: String, val detail: String)

internal data class DemoState(
    val request: AsyncState<Profile> = AsyncState.Idle,
    val attempts: Int = 0,
)

internal sealed interface DemoAction {
    data object Load : DemoAction
    data object Fail : DemoAction
    data object Retry : DemoAction
    data object Cancel : DemoAction
    data class TaskChanged(val request: AsyncState<Profile>) : DemoAction
}

internal sealed interface DemoEffect {
    data class RunRequest(val fail: Boolean) : DemoEffect
    data object CancelRequest : DemoEffect
}

internal val demoReducer = Reducer<DemoState, DemoAction, DemoEffect> { state, action ->
    when (action) {
        DemoAction.Load -> StoreUpdate(
            state.copy(request = AsyncState.Loading, attempts = state.attempts + 1),
            listOf(DemoEffect.RunRequest(fail = false)),
        )
        DemoAction.Fail -> StoreUpdate(
            state.copy(request = AsyncState.Loading, attempts = state.attempts + 1),
            listOf(DemoEffect.RunRequest(fail = true)),
        )
        DemoAction.Retry -> StoreUpdate(
            state.copy(request = AsyncState.Loading, attempts = state.attempts + 1),
            listOf(DemoEffect.RunRequest(fail = false)),
        )
        DemoAction.Cancel -> StoreUpdate(
            state.copy(request = AsyncState.Cancelled),
            listOf(DemoEffect.CancelRequest),
        )
        is DemoAction.TaskChanged -> StoreUpdate(state.copy(request = action.request))
    }
}

/** 展示共享状态、操作归约、异步请求、失败恢复和取消的演示控制器。 */
internal class DemoPresenter(parentScope: CoroutineScope) {
    private val store = StateStore(DemoState(), parentScope, demoReducer)
    private val task = CoroutineTask<Boolean, Profile>(
        parentScope = parentScope,
        execute = { shouldFail ->
            delay(1_200)
            if (shouldFail) {
                throw IllegalStateException("演示请求失败")
            }
            Profile("林远", "跨端共享状态已从异步任务加载")
        },
        mapFailure = { TaskFailure("演示请求失败，请重试", "demo_request_failed") },
    )
    private val job: Job = parentScope.launch {
        store.effects.collect { effect ->
            when (effect) {
                is DemoEffect.RunRequest -> task.start(effect.fail)
                DemoEffect.CancelRequest -> task.cancel()
            }
        }
    }
    private val stateJob: Job = parentScope.launch {
        task.state.collect { request -> store.dispatch(DemoAction.TaskChanged(request)) }
    }

    val state: StateFlow<DemoState> = store.state

    /** 将用户操作交给共享状态仓库。 */
    suspend fun dispatch(action: DemoAction) {
        store.dispatch(action)
    }

    /** 释放控制器及其子任务。 */
    public suspend fun close() {
        job.cancel()
        stateJob.cancel()
        task.close()
        store.close()
    }
}
