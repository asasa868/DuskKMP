package io.github.asasa868.dusk.state.offline

import io.github.asasa868.dusk.core.DuskFailure
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.time.Clock

/** 缓存优先、网络优先或先旧后新。 */
public enum class OfflineStrategy { CACHE_FIRST, NETWORK_FIRST, STALE_WHILE_REVALIDATE }
/** 数据实际来源。 */
public enum class OfflineOrigin { CACHE, NETWORK }
/** 缓存使用墙钟时间。 */
public data class OfflineValue<T>(val data: T, val updatedAtMillis: Long)
/** 持久层在写入完成后返回。 */
public interface OfflineCache<T> {
    /** 读取最后的成功值。 */
    public suspend fun read(): OfflineValue<T>?
    /** 替换缓存。 */
    public suspend fun write(value: OfflineValue<T>)
}
/** 区分已有内容与刷新错误。 */
public data class OfflineState<T>(
    val data: T? = null, val source: OfflineOrigin? = null, val updatedAtMillis: Long? = null,
    val isRefreshing: Boolean = false, val error: DuskFailure? = null,
)

/** 同一资源共享一个加载任务，强刷只跳过有效期判断。 */
public class OfflineFirstResource<T : Any>(
    private val cache: OfflineCache<T>, private val strategy: OfflineStrategy = OfflineStrategy.CACHE_FIRST,
    private val ttlMillis: Long = 300_000, private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val timeoutMillis: Long = 15_000, private val source: suspend () -> T,
) {
    init { require(ttlMillis >= 0 && timeoutMillis > 0) }
    private val mutable = MutableStateFlow(OfflineState<T>())
    private val flight = MutableStateFlow<Job?>(null)
    public val state: StateFlow<OfflineState<T>> = mutable.asStateFlow()

    /** 按策略加载。 */
    public fun start(scope: CoroutineScope): Job = request(scope, false)
    /** 强制刷新，并复用尚未结束的请求。 */
    public fun refresh(scope: CoroutineScope): Job = request(scope, true)

    private fun request(scope: CoroutineScope, force: Boolean): Job {
        while (true) {
            val previous = flight.value
            if (previous != null && !previous.isCompleted) return previous
            val job = scope.launch(start = CoroutineStart.LAZY) { load(force) }
            if (flight.compareAndSet(previous, job)) {
                job.invokeOnCompletion { flight.compareAndSet(job, null) }
                job.start()
                return job
            }
            job.cancel()
        }
    }

    private suspend fun cached(): OfflineValue<T>? = try { cache.read() } catch (error: Exception) {
        if (error is CancellationException) throw error
        null
    }

    private suspend fun load(force: Boolean) {
        var old: OfflineValue<T>? = null
        mutable.update { it.copy(isRefreshing = true, error = null) }
        var code = "offline_fetch_failed"
        try {
            if (strategy != OfflineStrategy.NETWORK_FIRST) {
                old = cached()
                if (old != null) {
                    val fresh = nowMillis() - old.updatedAtMillis in 0 until ttlMillis
                    val done = !force && strategy == OfflineStrategy.CACHE_FIRST && fresh
                    mutable.value = OfflineState(old.data, OfflineOrigin.CACHE, old.updatedAtMillis, !done)
                    if (done) return
                }
            }
            val data = withTimeoutOrNull(timeoutMillis) { source() } ?: run {
                code = "task_timeout"
                error("资源加载超时")
            }
            currentCoroutineContext().ensureActive()
            val value = OfflineValue(data, nowMillis())
            code = "offline_write_failed"
            cache.write(value)
            currentCoroutineContext().ensureActive()
            mutable.value = OfflineState(data, OfflineOrigin.NETWORK, value.updatedAtMillis)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            val fallback = old ?: cached()
            val failure = DuskFailure("资源刷新失败", code)
            mutable.value = if (fallback == null) mutable.value.copy(error = failure) else
                OfflineState(fallback.data, OfflineOrigin.CACHE, fallback.updatedAtMillis, error = failure)
        } finally {
            mutable.update { it.copy(isRefreshing = false) }
        }
    }
}
