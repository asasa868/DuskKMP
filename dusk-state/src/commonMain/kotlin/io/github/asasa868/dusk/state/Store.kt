package io.github.asasa868.dusk.state

import io.github.asasa868.dusk.core.DuskResource
import io.github.asasa868.dusk.core.DuskLifecycleException
import io.github.asasa868.dusk.core.DuskPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext

/** 描述一次操作处理后的新状态与临时事件。 */
public data class StoreUpdate<State, Effect>(
    val state: State,
    val effects: List<Effect> = emptyList(),
)

/** 将当前状态与动作映射为下一状态和临时事件。实现必须保持纯函数语义。 */
public fun interface Reducer<State, Action, Effect> {
    public fun reduce(state: State, action: Action): StoreUpdate<State, Effect>
}

/** 持有不可变状态，串行归约；临时界面事件有界缓冲，慢观察者丢弃旧事件。 */
public class StateStore<State, Action, Effect>(
    initialState: State,
    parentScope: CoroutineScope,
    private val reducer: Reducer<State, Action, Effect>,
    effectBufferCapacity: Int = 64,
) : DuskResource {
    init { require(effectBufferCapacity > 0) { "临时事件缓冲容量必须大于零" } }
    private val lifecycleJob: Job = SupervisorJob(parentScope.coroutineContext[Job])
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(initialState)
    private val mutableEffects = MutableSharedFlow<Effect>()
    private val dropped = MutableStateFlow(0L)
    private val pending = Channel<Effect>(effectBufferCapacity, BufferOverflow.DROP_OLDEST) {
        // 回调也可能由取消触发，计数包含关闭时尚未交付的事件。
        while (true) {
            val before = dropped.value
            if (dropped.compareAndSet(before, before + 1)) break
        }
    }
    private val pump = CoroutineScope(parentScope.coroutineContext + lifecycleJob).launch {
        for (effect in pending) mutableEffects.emit(effect)
    }
    private var closed = false

    /** 最新状态的热流；新观察者立即收到当前值。 */
    public val state: StateFlow<State> = mutableState.asStateFlow()

    /** 临时广播事件；没有观察者时不保存，慢观察者丢弃最旧事件，不用于驱动必需业务命令。 */
    public val effects: Flow<Effect> = mutableEffects.asSharedFlow()

    /** 因队列溢出或关闭而丢弃的排队事件总数，不含泵已取出的事件。 */
    public val droppedEffects: StateFlow<Long> = dropped.asStateFlow()

    /** 按获取串行锁的顺序处理动作；归约抛错不提交状态，事件投递不挂起持锁者。 */
    public suspend fun dispatch(action: Action) {
        mutex.withLock {
            if (closed) throw DuskLifecycleException(DuskPhase.CLOSED)
            lifecycleJob.ensureActive()
            currentCoroutineContext().ensureActive()
            val update = reducer.reduce(mutableState.value, action)
            mutableState.value = update.state
            update.effects.forEach { effect -> check(pending.trySend(effect).isSuccess) }
        }
    }

    /** 关闭仓库并取消其子作用域。 */
    override suspend fun close() {
        mutex.withLock {
            if (!closed) {
                closed = true
                pending.cancel()
                lifecycleJob.cancel()
            }
        }
        pump.join()
    }
}
