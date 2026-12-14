package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.FailureCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** 值类型网络结果；取消和程序错误仍抛出，不伪装成普通失败。 */
public sealed interface NetworkResult<out Value> {
    /** 已解码并适配的业务结果。 */
    public data class Success<Value>(public val value: Value) : NetworkResult<Value>
    /** 仅包含可展示的结构化失败，不保存原始异常。 */
    public data class Failure(public val failure: DuskFailure) : NetworkResult<Nothing>
}

/** 捕获稳定网络异常，取消及适配器程序错误保持原始语义。 */
public suspend fun <Value> networkResult(operation: suspend () -> Value): NetworkResult<Value> = try {
    NetworkResult.Success(operation())
} catch (failure: NetworkException) {
    NetworkResult.Failure(failure.failure)
}

/** 显式重试预算；次数包含首次调用，默认一次，不自动重试传输或 HTTP 失败。 */
public data class RetryPolicy(
    public val maxAttempts: Int = 1,
    public val initialDelayMillis: Long = 100,
    public val maxDelayMillis: Long = 2_000,
    public val totalTimeoutMillis: Long = 15_000,
) {
    init {
        require(maxAttempts in 1..100) { "尝试次数必须为一到一百" }
        require(initialDelayMillis >= 0 && maxDelayMillis >= initialDelayMillis) { "重试等待范围非法" }
        require(totalTimeoutMillis > 0) { "重试整体期限必须大于零" }
    }
}

private data class RetryValue<Value>(val value: Value)

/**
 * 以总期限执行宿主明确声明可重复的操作，仅重试稳定超时异常。
 * 宿主负责操作幂等、请求体可重放和认证副作用；需要冻结网络请求时应使用显式容灾插件。
 */
public suspend fun <Value> retryNetwork(
    policy: RetryPolicy = RetryPolicy(),
    operation: suspend () -> Value,
): Value {
    var lastTimeout: NetworkException? = null
    val completed = withTimeoutOrNull(policy.totalTimeoutMillis) {
        var waitMillis = policy.initialDelayMillis
        var attempt = 0
        while (true) {
            attempt++
            try {
                return@withTimeoutOrNull RetryValue(operation())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: NetworkException) {
                lastTimeout = failure
                if (failure.failure.category != FailureCategory.TIMEOUT || attempt >= policy.maxAttempts) throw failure
            }
            delay(waitMillis)
            waitMillis = if (waitMillis > policy.maxDelayMillis / 2) policy.maxDelayMillis
                else (waitMillis * 2).coerceAtMost(policy.maxDelayMillis)
        }
        @Suppress("UNREACHABLE_CODE")
        error("不可达的重试结果")
    } ?: throw (lastTimeout ?: NetworkException(DuskFailure("请求超时", "network_timeout", FailureCategory.TIMEOUT)))
    return completed.value
}

