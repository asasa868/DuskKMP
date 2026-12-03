package io.github.asasa868.dusk.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.ensureActive

/** 描述一次操作处理后的新状态与临时事件。 */
public data class StoreUpdate<State, Effect>(
    val state: State,
    val effects: List<Effect> = emptyList(),
)

/** 将当前状态与 action 映射为下一状态和 effect。实现必须保持纯函数语义。 */
public fun interface Reducer<State, Action, Effect> {
    public fun reduce(state: State, action: Action): StoreUpdate<State, Effect>
}

/** 持有不可变状态，并按 action 顺序发布 reducer 生成的临时 effect。 */
public class StateStore<State, Action, Effect>(
    initialState: State,
    parentScope: CoroutineScope,
    private val reducer: Reducer<State, Action, Effect>,
) {
    private val lifecycleJob: Job = SupervisorJob(parentScope.coroutineContext[Job])
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(initialState)
    private val mutableEffects = MutableSharedFlow<Effect>()
    private var closed = false

    /** 最新狀態的熱流；新 collector 立即收到目前值。 */
    public val state: StateFlow<State> = mutableState.asStateFlow()

    /** 單次廣播 effect；沒有 collector 時不重播，使用方應先收集再 dispatch。 */
    public val effects: Flow<Effect> = mutableEffects.asSharedFlow()

    /** 依呼叫順序串行处理 action；reducer 抛错时当前状态保持不变。 */
    public suspend fun dispatch(action: Action) {
        lifecycleJob.ensureActive()
        mutex.withLock {
            check(!closed) { "状态仓库已关闭" }
            lifecycleJob.ensureActive()
            val update = reducer.reduce(mutableState.value, action)
            mutableState.value = update.state
            update.effects.forEach { effect -> mutableEffects.emit(effect) }
        }
    }

    /** 关闭仓库并取消其子作用域。 */
    public suspend fun close() {
        mutex.withLock {
            if (!closed) {
                closed = true
                lifecycleJob.cancel()
            }
        }
    }
}
