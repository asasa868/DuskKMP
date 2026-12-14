package io.github.asasa868.dusk.samples.compose

import io.github.asasa868.dusk.state.LoadState
import io.github.asasa868.dusk.state.CoroutineTask
import io.github.asasa868.dusk.state.Reducer
import io.github.asasa868.dusk.state.StateStore
import io.github.asasa868.dusk.state.StoreUpdate
import io.github.asasa868.dusk.core.DuskFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.joinAll
import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

@Serializable
internal data class Profile(val id: String, val displayName: String)

internal data class DemoState(
    val request: LoadState<Profile> = LoadState.Idle,
    val attempts: Int = 0,
)

internal sealed interface DemoAction {
    data object Load : DemoAction
    data object Fail : DemoAction
    data object Retry : DemoAction
    data object Slow : DemoAction
    data object Cancel : DemoAction
    data class TaskChanged(val request: LoadState<Profile>) : DemoAction
}

internal sealed interface DemoEffect {
    data class RunRequest(val fail: Boolean, val slow: Boolean = false) : DemoEffect
    data object CancelRequest : DemoEffect
}

internal val demoReducer = Reducer<DemoState, DemoAction, DemoEffect> { state, action ->
    when (action) {
        DemoAction.Load -> StoreUpdate(
            state.copy(request = LoadState.Loading, attempts = state.attempts + 1),
            listOf(DemoEffect.RunRequest(fail = false)),
        )
        DemoAction.Fail -> StoreUpdate(
            state.copy(request = LoadState.Loading, attempts = state.attempts + 1),
            listOf(DemoEffect.RunRequest(fail = true)),
        )
        DemoAction.Retry -> StoreUpdate(
            state.copy(request = LoadState.Loading, attempts = state.attempts + 1),
            listOf(DemoEffect.RunRequest(fail = false)),
        )
        DemoAction.Slow -> StoreUpdate(
            state.copy(request = LoadState.Loading, attempts = state.attempts + 1),
            listOf(DemoEffect.RunRequest(fail = false, slow = true)),
        )
        DemoAction.Cancel -> StoreUpdate(
            state.copy(request = LoadState.Cancelled),
            listOf(DemoEffect.CancelRequest),
        )
        is DemoAction.TaskChanged -> StoreUpdate(state.copy(request = action.request))
    }
}

/** 展示共享状态、操作归约、异步请求、失败恢复和取消的演示控制器。 */
internal class DemoPresenter(parentScope: CoroutineScope, repository: ProfileRepository, attempts: Int = 0) {
    private val store = StateStore(DemoState(attempts = attempts), parentScope, demoReducer)
    private val task = CoroutineTask<DemoEffect.RunRequest, Profile>(
        parentScope = parentScope,
        execute = { request -> repository.load(if (request.slow) "slow" else if (request.fail) "failure" else "success") },
        mapFailure = { error -> (error as? io.github.asasa868.dusk.network.NetworkException)?.failure
            ?: DuskFailure("演示请求失败，请重试", "demo_request_failed") },
    )
    private val requestJobs = mutableSetOf<Job>()
    private val job: Job = parentScope.launch(start = CoroutineStart.UNDISPATCHED) {
        store.effects.collect { effect ->
            when (effect) {
                is DemoEffect.RunRequest -> {
                    requestJobs.removeAll { it.isCompleted }
                    requestJobs += task.start(effect)
                }
                DemoEffect.CancelRequest -> task.cancel()
            }
        }
    }
    private val stateJob: Job = parentScope.launch(start = CoroutineStart.UNDISPATCHED) {
        task.state.collect { request -> store.dispatch(DemoAction.TaskChanged(request)) }
    }

    val state: StateFlow<DemoState> = store.state

    /** 将用户操作交给共享状态仓库。 */
    suspend fun dispatch(action: DemoAction) {
        store.dispatch(action)
    }

    /** 释放控制器及其子任务。 */
    public suspend fun close() {
        job.cancelAndJoin()
        stateJob.cancelAndJoin()
        task.close()
        requestJobs.toList().joinAll()
        store.close()
    }
}
