package io.github.asasa868.dusk.state

import io.github.asasa868.dusk.core.DuskResource
import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.DuskLifecycleException
import io.github.asasa868.dusk.core.DuskPhase
import io.github.asasa868.dusk.core.FailureCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 表示异步任务的公开状态。 */
public sealed interface LoadState<out Value> {
    public data object Idle : LoadState<Nothing>
    public data object Loading : LoadState<Nothing>
    public data class Success<Value>(val value: Value) : LoadState<Value>
    public data class Failure(val error: DuskFailure) : LoadState<Nothing>
    public data object Cancelled : LoadState<Nothing>
}

/** 为一个请求输入提供可取消、只保留最新请求结果的异步任务。 */
public class CoroutineTask<Input, Output>(
    parentScope: CoroutineScope,
    private val execute: suspend (Input) -> Output,
    private val mapFailure: (Throwable) -> DuskFailure = { DuskFailure("任务执行失败") },
    private val timeoutMillis: Long? = null,
) : DuskResource {
    init { require(timeoutMillis == null || timeoutMillis > 0) { "任务期限必须大于零" } }
    private val lifecycleJob: Job = SupervisorJob(parentScope.coroutineContext[Job])
    private val taskScope = CoroutineScope(parentScope.coroutineContext + lifecycleJob)
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow<LoadState<Output>>(LoadState.Idle)
    private var generation = 0L
    private var currentJob: Job? = null
    private var closed = false

    /** 当前任务状态的热流；新观察者立即收到目前值。 */
    public val state: StateFlow<LoadState<Output>> = mutableState.asStateFlow()

    /** 启动请求并取消此前请求；返回的任务句柄也可由调用方直接取消。 */
    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    public suspend fun start(input: Input): Job = mutex.withLock {
        if (closed) throw DuskLifecycleException(DuskPhase.CLOSED)
        currentCoroutineContext().ensureActive()
        taskScope.coroutineContext[Job]?.ensureActive()
        generation += 1
        val requestGeneration = generation
        currentJob?.cancel()
        mutableState.value = LoadState.Loading
        // 原子启动确保执行体至少进入取消处理；业务操作仍须先通过取消检查。
        taskScope.launch(start = CoroutineStart.ATOMIC) {
            try {
                currentCoroutineContext().ensureActive()
                val outcome = try {
                    if (timeoutMillis == null) LoadState.Success(execute(input))
                    else withTimeoutOrNull(timeoutMillis) { LoadState.Success(execute(input)) }
                        ?: LoadState.Failure(DuskFailure("任务执行超时", "task_timeout", FailureCategory.TIMEOUT))
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (failure: Throwable) {
                    val mapped = try { mapFailure(failure) }
                    catch (cancellation: CancellationException) { throw cancellation }
                    catch (_: Throwable) { DuskFailure("任务执行失败") }
                    LoadState.Failure(mapped)
                }
                currentCoroutineContext().ensureActive()
                mutex.withLock {
                    if (!closed && requestGeneration == generation) mutableState.value = outcome
                }
            } catch (cancellation: CancellationException) {
                withContext(NonCancellable) {
                    mutex.withLock {
                        if (!closed && requestGeneration == generation) mutableState.value = LoadState.Cancelled
                    }
                }
                throw cancellation
            }
        }.also { currentJob = it }
    }

    /** 取消当前请求并发布取消状态。 */
    public suspend fun cancel() {
        mutex.withLock {
            if (!closed) {
                generation += 1
                currentJob?.cancel()
                mutableState.value = LoadState.Cancelled
            }
        }
    }

    /** 关闭任务并取消其全部子任务。 */
    override suspend fun close() {
        mutex.withLock {
            if (!closed) {
                closed = true
                generation += 1
                currentJob?.cancel()
                mutableState.value = LoadState.Cancelled
                lifecycleJob.cancel()
            }
        }
    }
}
