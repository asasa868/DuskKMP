package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.core.DuskContext
import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.DuskPlugin
import io.github.asasa868.dusk.core.FailureCategory
import io.github.asasa868.dusk.core.ResourceBinding
import io.github.asasa868.dusk.core.ServiceKey
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** 显式重试的安装包装；与普通 Network 使用同一服务键，不能同时安装。 */
public data class NetworkRetryConfiguration(
    public val network: NetworkConfiguration,
    public val retryPolicy: RetryPolicy,
)

/**
 * 仅在调用方明确开启时安装的网络重试。
 * 重放发生在冻结后的传输请求上，不重新执行调用方的请求配置、认证或编码逻辑；
 * 只重试无请求体的 GET/HEAD 的稳定超时失败，HTTP、解码、业务与取消保持原语义。
 */
public object NetworkWithRetry : DuskPlugin<NetworkRetryConfiguration, DuskNetwork> {
    override val key: ServiceKey<DuskNetwork> = Network.key

    override fun freeze(configuration: NetworkRetryConfiguration): NetworkRetryConfiguration =
        configuration.copy(network = Network.freeze(configuration.network))

    override fun validate(configuration: NetworkRetryConfiguration) {
        Network.validate(configuration.network)
        require(configuration.retryPolicy.maxAttempts > 1) { "安装重试插件时尝试次数必须大于一" }
        require(configuration.network.client == null) { "重试插件不能借用宿主共享客户端" }
    }

    override suspend fun create(
        context: DuskContext,
        configuration: NetworkRetryConfiguration,
    ): ResourceBinding<DuskNetwork> =
        createNetwork(context, configuration.network, failover = null, retry = configuration.retryPolicy)
}

/**
 * 在传输层重放同一个已冻结请求；每次尝试共享总期限，延迟按指数退避有上限。
 * 调用方配置只在上游请求管线执行一次，因此重试不会重复运行认证或改变编码后的地址。
 */
internal fun installTimeoutRetry(client: HttpClient, policy: RetryPolicy) {
    if (policy.maxAttempts <= 1) return
    client.plugin(HttpSend).intercept { request ->
        if (!request.isBodylessReadRequest()) return@intercept execute(request)
        var lastFailure: Throwable? = null
        val response = withTimeoutOrNull(policy.totalTimeoutMillis) {
            var waitMillis = policy.initialDelayMillis
            var attempt = 1
            while (true) {
                try {
                    return@withTimeoutOrNull execute(request)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    if (!failure.isTimeoutFailure()) throw failure
                    lastFailure = failure
                    if (attempt >= policy.maxAttempts) throw failure
                }
                delay(waitMillis)
                waitMillis = if (waitMillis > policy.maxDelayMillis / 2) policy.maxDelayMillis
                    else (waitMillis * 2).coerceAtMost(policy.maxDelayMillis)
                attempt++
            }
            @Suppress("UNREACHABLE_CODE")
            null
        }
        response ?: throw (lastFailure ?: NetworkException(
            DuskFailure("请求超时", "network_timeout", FailureCategory.TIMEOUT),
        ))
    }
}
