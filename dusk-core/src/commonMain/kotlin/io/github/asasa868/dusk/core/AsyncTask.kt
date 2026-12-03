package io.github.asasa868.dusk.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 表示异步任务的公开状态。 */
public sealed interface AsyncState<out Value> {
    public data object Idle : AsyncState<Nothing>
    public data object Loading : AsyncState<Nothing>
    public data class Success<Value>(val value: Value) : AsyncState<Value>
    public data class Failure(val error: TaskFailure) : AsyncState<Nothing>
    public data object Cancelled : AsyncState<Nothing>
}

/** 不包含原始异常或敏感调用栈的稳定错误信息。 */
public data class TaskFailure(val message: String, val code: String? = null)

/** 为一个请求输入提供可取消、只保留最新请求结果的异步任务。 */
public class CoroutineTask<Input, Output>(
    parentScope: CoroutineScope,
    private val execute: suspend (Input) -> Output,
    private val mapFailure: (Throwable) -> TaskFailure = { TaskFailure("任务执行失败") },
) {
    private val lifecycleJob: Job = SupervisorJob(parentScope.coroutineContext[Job])
    private val taskScope = CoroutineScope(parentScope.coroutineContext + lifecycleJob)
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow<AsyncState<Output>>(AsyncState.Idle)
    private var generation = 0L
    private var currentJob: Job? = null
    private var closed = false

    /** 当前任务状态的热流；新 collector 立即收到目前值。 */
    public val state: StateFlow<AsyncState<Output>> = mutableState.asStateFlow()

    /** 启动请求并取消此前请求；返回的 job 也可由调用方直接取消。 */
    public suspend fun start(input: Input): Job = mutex.withLock {
        check(!closed) { "异步任务已关闭" }
        taskScope.coroutineContext[Job]?.ensureActive()
        generation += 1
        val requestGeneration = generation
        currentJob?.cancel()
        mutableState.value = AsyncState.Loading
        taskScope.launch {
            try {
                val result = execute(input)
                mutex.withLock {
                    if (!closed && requestGeneration == generation) {
                        mutableState.value = AsyncState.Success(result)
                    }
                }
            } catch (cancellation: CancellationException) {
                withContext(NonCancellable) {
                    mutex.withLock {
                        if (!closed && requestGeneration == generation) {
                            mutableState.value = AsyncState.Cancelled
                        }
                    }
                }
                throw cancellation
            } catch (failure: Throwable) {
                val mappedFailure = runCatching { mapFailure(failure) }
                    .getOrDefault(TaskFailure("任务执行失败"))
                mutex.withLock {
                    if (!closed && requestGeneration == generation) {
                        mutableState.value = AsyncState.Failure(mappedFailure)
                    }
                }
            }
        }.also { currentJob = it }
    }

    /** 取消当前请求并发布取消状态。 */
    public suspend fun cancel() {
        mutex.withLock {
            if (!closed) {
                generation += 1
                currentJob?.cancel()
                mutableState.value = AsyncState.Cancelled
            }
        }
    }

    /** 关闭任务并取消其全部子任务。 */
    public suspend fun close() {
        mutex.withLock {
            if (!closed) {
                closed = true
                generation += 1
                currentJob?.cancel()
                mutableState.value = AsyncState.Cancelled
                lifecycleJob.cancel()
            }
        }
    }
}
