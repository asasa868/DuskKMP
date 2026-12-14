package io.github.asasa868.dusk.state.page

import io.github.asasa868.dusk.core.DuskResource
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

/** 版本与页面标识共同隔离快照，禁止序列化效果。 */
public data class PageSnapshot(val schema: Int, val pageKey: String, val payload: String)

/** 轻量快照仓，在页面所属线程读写。 */
public interface PageSnapshotStore {
    /** 读取指定页面。 */
    public fun read(key: String): PageSnapshot?
    /** 原子替换指定页面的快照。 */
    public fun write(snapshot: PageSnapshot)
    /** 仅丢弃损坏的页面。 */
    public fun remove(key: String)
}

/** 业务负责稳定的状态格式。 */
public interface StateCodec<S> {
    /** 编码可恢复的字段。 */
    public fun encode(state: S): String
    /** 无法恢复时抛出异常。 */
    public fun decode(payload: String): S
}

/** 定义页面的恢复边界。 */
public class PageRecovery<S>(
    public val pageKey: String, public val codec: StateCodec<S>, public val store: PageSnapshotStore,
    public val schema: Int = 1,
) {
    init { require(pageKey.isNotBlank() && schema > 0) }
}

/** 仅保存状态，任务由独立子作用域管理，效果单消费且有界。 */
public class PageController<S : Any, E : Any>(
    initial: S, scope: CoroutineScope, capacity: Int = 32,
    private val recovery: PageRecovery<S>? = null, private val onError: (Throwable) -> Unit = {},
) : DuskResource {
    init { require(capacity in 1 until Int.MAX_VALUE) }
    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val tasks = CoroutineScope(scope.coroutineContext + job)
    private val channel = Channel<E>(capacity)
    private val mutable = MutableStateFlow(restore() ?: initial)
    public val state: StateFlow<S> = mutable.asStateFlow()
    public val effects: Flow<E> = channel.receiveAsFlow()
    init { job.invokeOnCompletion { channel.cancel() } }

    private fun restore(): S? {
        val config = recovery ?: return null
        return try {
            val snapshot = config.store.read(config.pageKey) ?: return null
            require(snapshot.schema == config.schema && snapshot.pageKey == config.pageKey)
            config.codec.decode(snapshot.payload)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            discard(config, error)
            null
        }
    }

    private fun discard(config: PageRecovery<S>, error: Exception) {
        try { config.store.remove(config.pageKey) } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            error.addSuppressed(failure)
        }
        onError(error)
    }

    /** 原子更新，转换函数须无副作用。 */
    public fun updateState(transform: (S) -> S) { mutable.update { job.ensureActive(); transform(it) } }
    /** 替换页面状态。 */
    public fun setState(value: S) { updateState { value } }
    /** 队列已满时挂起。 */
    public suspend fun emitEffect(effect: E) { job.ensureActive(); channel.send(effect) }
    /** 队列已满或已关闭时返回假。 */
    public fun tryEmitEffect(effect: E): Boolean = job.isActive && channel.trySend(effect).isSuccess
    /** 启动页面任务，向回调报告非取消异常。 */
    public fun launchTask(block: suspend () -> Unit): Job = tasks.launch {
        try { block() } catch (error: Exception) {
            if (error is CancellationException) throw error
            onError(error)
        }
    }

    /** 按页面版本保存，未配置或保存失败时返回假。 */
    public fun saveState(): Boolean {
        val config = recovery ?: return false
        if (!job.isActive) return false
        val payload = try { config.codec.encode(state.value) } catch (error: Exception) {
            if (error is CancellationException) throw error
            discard(config, error)
            return false
        }
        return try {
            config.store.write(PageSnapshot(config.schema, config.pageKey, payload))
            true
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            onError(error)
            false
        }
    }

    internal fun cancel() { channel.cancel(); job.cancel() }
    override suspend fun close() { cancel(); job.join() }
}
