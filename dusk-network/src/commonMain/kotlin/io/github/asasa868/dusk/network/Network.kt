package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.core.DuskContext
import io.github.asasa868.dusk.core.DuskDiagnostic
import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.DuskLifecycleException
import io.github.asasa868.dusk.core.DuskPhase
import io.github.asasa868.dusk.core.DuskPlugin
import io.github.asasa868.dusk.core.DuskService
import io.github.asasa868.dusk.core.FailureCategory
import io.github.asasa868.dusk.core.ResourceBinding
import io.github.asasa868.dusk.core.ServiceKey
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.ResponseException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** 原生客户端工厂；接收框架配置并返回新建且由框架关闭的客户端。 */
public typealias HttpClientFactory = (HttpClientConfig<*>.() -> Unit) -> HttpClient

/** 创建当前平台的默认引擎；返回资源由调用者负责关闭。 */
public fun createPlatformHttpClient(configure: HttpClientConfig<*>.() -> Unit = {}): HttpClient =
    platformHttpClient(configure)

internal expect fun platformHttpClient(configure: HttpClientConfig<*>.() -> Unit): HttpClient

/**
 * 显式网络配置；注入的客户端始终借用，不改变其原生配置或关闭它。
 * 明文地址须显式允许，仅供可控开发服务；原生配置入口只用于新建客户端。
 */
public data class NetworkConfiguration(
    public val baseUrl: String,
    public val json: Json = Json,
    public val requestTimeoutMillis: Long = 15_000,
    public val connectTimeoutMillis: Long = 10_000,
    public val socketTimeoutMillis: Long = 15_000,
    public val allowInsecureHttp: Boolean = false,
    public val client: HttpClient? = null,
    public val clientFactory: HttpClientFactory? = null,
    public val configureClient: (HttpClientConfig<*>.() -> Unit)? = null,
)

/** 安全失败信息与内部诊断原因分离；界面只读取失败模型。 */
public class NetworkException(public val failure: DuskFailure, cause: Throwable? = null) :
    Exception(failure.message, cause) {
    /** 每次请求独立生成的白名单诊断，不通过共享可变状态传递结果。 */
    public val diagnostic: DuskDiagnostic = DuskDiagnostic("network", failure.code, DuskPhase.READY, failure.correlationId)
}

/** 显式安装网络能力；读取组件键不会创建连接或启动请求。 */
public object Network : DuskPlugin<NetworkConfiguration, DuskNetwork> {
    override val key: ServiceKey<DuskNetwork> = ServiceKey("network")

    override fun freeze(configuration: NetworkConfiguration): NetworkConfiguration = configuration.copy()

    override fun validate(configuration: NetworkConfiguration) {
        val url = Url(configuration.baseUrl)
        require(url.protocol == URLProtocol.HTTPS || (url.protocol == URLProtocol.HTTP && configuration.allowInsecureHttp)) {
            "地址必须使用加密协议，开发明文请求须显式允许"
        }
        require(url.host.isNotBlank() && url.user.isNullOrEmpty() && url.password.isNullOrEmpty()) { "地址不能包含凭据" }
        require(url.parameters.isEmpty() && url.fragment.isEmpty()) { "基础地址不能包含查询或片段" }
        require(configuration.requestTimeoutMillis > 0 && configuration.connectTimeoutMillis > 0 && configuration.socketTimeoutMillis > 0) {
            "网络超时必须大于零"
        }
        require(configuration.client == null || (configuration.clientFactory == null && configuration.configureClient == null)) {
            "借用客户端须由宿主配置，不能同时指定工厂或新建配置"
        }
    }

    override suspend fun create(context: DuskContext, configuration: NetworkConfiguration): ResourceBinding<DuskNetwork> {
        return createNetwork(context, configuration, failover = null, retry = null)
    }
}

/** 显式选择受限域名容灾；与普通 Network 使用同一服务键，不能同时安装。 */
public data class NetworkFailoverConfiguration(
    public val network: NetworkConfiguration,
    public val policy: DuskFailoverPolicy,
)

/** 仅在调用方明确给出备地址时安装网络容灾。 */
public object NetworkWithFailover : DuskPlugin<NetworkFailoverConfiguration, DuskNetwork> {
    override val key: ServiceKey<DuskNetwork> = Network.key

    override fun freeze(configuration: NetworkFailoverConfiguration): NetworkFailoverConfiguration =
        configuration.copy(
            network = Network.freeze(configuration.network),
            policy = configuration.policy.copy(
                backupBaseUrls = configuration.policy.backupBaseUrls.toList(),
                forwardSensitiveHeaders = configuration.policy.forwardSensitiveHeaders.toSet(),
            ),
        )

    override fun validate(configuration: NetworkFailoverConfiguration) {
        Network.validate(configuration.network)
        validateFailover(configuration.network, configuration.policy)
    }

    override suspend fun create(
        context: DuskContext,
        configuration: NetworkFailoverConfiguration,
    ): ResourceBinding<DuskNetwork> = createNetwork(context, configuration.network, configuration.policy, retry = null)
}

internal suspend fun createNetwork(
    context: DuskContext,
    configuration: NetworkConfiguration,
    failover: DuskFailoverPolicy?,
    retry: RetryPolicy?,
    install: ((HttpClient) -> Unit)? = null,
): ResourceBinding<DuskNetwork> {
    val client = configuration.client ?: (configuration.clientFactory ?: ::createPlatformHttpClient) {
        expectSuccess = false
        if (failover != null) followRedirects = false
        install(HttpTimeout) {
            requestTimeoutMillis = configuration.requestTimeoutMillis
            connectTimeoutMillis = configuration.connectTimeoutMillis
            socketTimeoutMillis = configuration.socketTimeoutMillis
        }
        configuration.configureClient?.invoke(this)
    }
    if (failover != null) installDomainFailover(client, configuration.baseUrl, failover)
    if (retry != null) installTimeoutRetry(client, retry)
    install?.invoke(client)
    return ResourceBinding(DuskNetwork(configuration, client, context.environment.closeTimeoutMillis))
}

private data class RequestLease(val closed: Boolean = false, val jobs: Set<Job> = emptySet())
private data class ResponseBox<Value>(val value: Value)

/** 实例隔离的网络服务；仅取消自身请求，借用客户端不受实例关闭影响。 */
public class DuskNetwork internal constructor(
    private val configuration: NetworkConfiguration,
    private val client: HttpClient,
    private val closeTimeoutMillis: Long,
) : DuskService() {
    private val lease = MutableStateFlow(RequestLease())
    private val closeGate = Mutex()
    private val closeResult = CompletableDeferred<Throwable?>()

    /** 当前实例登记的在途请求数；关闭后仍可读取用于资源核对。 */
    public val activeRequests: Int get() = lease.value.jobs.size

    /**
     * 获取完整响应并按调用方提供的模型解码，不猜成功码或拆除业务信封。
     * 原生请求扩展可设置头、参数和方法；取消异常原样透传，稳定网络失败抛网络异常。
     */
    public suspend fun <Value> get(
        path: String,
        deserializer: DeserializationStrategy<Value>,
        correlationId: String? = null,
        configure: HttpRequestBuilder.() -> Unit = {},
    ): Value = getAdapted(path, deserializer, correlationId, configure) { it }

    /**
     * 解码完整业务模型后显式适配；无信封、顶层或嵌套信封均由调用方定义。
     * 业务拒绝由适配器抛含业务类别的网络异常表达，适配器的程序错误不伪装为传输错误。
     */
    public suspend fun <Dto, Value> getAdapted(
        path: String,
        deserializer: DeserializationStrategy<Dto>,
        correlationId: String? = null,
        configure: HttpRequestBuilder.() -> Unit = {},
        adapt: (Dto) -> Value,
    ): Value {
        ensureServiceActive()
        require(!path.startsWith("//") && !path.contains("://")) { "请求路径必须相对于基础地址" }
        return coroutineScope {
            val request = async(start = CoroutineStart.LAZY) {
                val response = withTimeoutOrNull(configuration.requestTimeoutMillis) {
                    val text = transport(path, correlationId, configure)
                    val dto = try {
                        configuration.json.decodeFromString(deserializer, text)
                    } catch (error: SerializationException) {
                        throw failure(FailureCategory.DECODING, "network_decoding", "响应数据格式错误", correlationId, error)
                    } catch (error: IllegalArgumentException) {
                        throw failure(FailureCategory.DECODING, "network_decoding", "响应数据格式错误", correlationId, error)
                    }
                    ResponseBox(adapt(dto))
                } ?: throw failure(FailureCategory.TIMEOUT, "network_timeout", "请求超时", correlationId)
                currentCoroutineContext().ensureActive()
                response.value
            }
            while (true) {
                val before = lease.value
                if (before.closed) {
                    request.cancel()
                    throw DuskLifecycleException(DuskPhase.CLOSED)
                }
                if (lease.compareAndSet(before, before.copy(jobs = before.jobs + request))) break
            }
            try { request.await() }
            finally { lease.update { it.copy(jobs = it.jobs - request) } }
        }
    }

    private suspend fun transport(path: String, correlationId: String?, configure: HttpRequestBuilder.() -> Unit): String {
        try {
            val response = client.request(configuration.baseUrl.trimEnd('/') + "/" + path.trimStart('/')) {
                method = HttpMethod.Get
                expectSuccess = false
                if (correlationId != null) header("X-Request-ID", correlationId)
                configure()
            }
            if (response.status.value !in 200..299) {
                throw failure(FailureCategory.HTTP, "http_" + response.status.value, "服务器返回异常状态", correlationId)
            }
            return response.bodyAsText()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: NetworkException) { throw error }
        catch (error: ResponseException) {
            throw failure(FailureCategory.HTTP, "http_" + error.response.status.value, "服务器返回异常状态", correlationId, error)
        }
        catch (error: HttpRequestTimeoutException) {
            throw failure(FailureCategory.TIMEOUT, "network_timeout", "请求超时", correlationId, error)
        } catch (error: ConnectTimeoutException) {
            throw failure(FailureCategory.TIMEOUT, "network_connect_timeout", "连接超时", correlationId, error)
        } catch (error: SocketTimeoutException) {
            throw failure(FailureCategory.TIMEOUT, "network_socket_timeout", "读取超时", correlationId, error)
        } catch (error: UnsupportedOperationException) {
            throw failure(FailureCategory.PLATFORM_UNSUPPORTED, "network_unsupported", "当前平台不支持此请求", correlationId, error)
        } catch (error: Throwable) {
            currentCoroutineContext().ensureActive()
            throw failure(FailureCategory.TRANSPORT, "network_transport", "网络连接失败", correlationId, error)
        }
    }

    /** 关闭只执行一次；取消自身请求并等待结束，自建客户端及引擎均等待释放。 */
    override suspend fun close() {
        withContext(NonCancellable) {
            val leader = closeGate.withLock {
                if (lease.value.closed) false else {
                    lease.update { it.copy(closed = true) }
                    true
                }
            }
            if (leader) {
                var error: Throwable? = null
                try {
                    val jobs = lease.value.jobs.toList()
                    jobs.forEach { it.cancel() }
                    // 先发送自建客户端的取消与关闭信号，再按预算等待在途调用退出。
                    if (configuration.client == null) {
                        client.coroutineContext[Job]?.cancel()
                        client.close()
                    }
                    withTimeout(closeTimeoutMillis) {
                        jobs.joinAll()
                        lease.first { it.jobs.isEmpty() }
                        if (configuration.client == null) {
                            client.coroutineContext[Job]?.join()
                            client.engine.coroutineContext[Job]?.join()
                        }
                    }
                } catch (caught: Throwable) { error = caught }
                finally { closeResult.complete(error) }
            }
            closeResult.await()?.let { throw it }
        }
    }
}

private fun failure(category: FailureCategory, code: String, message: String, correlationId: String?, cause: Throwable? = null): NetworkException =
    NetworkException(DuskFailure(message, code, category, correlationId), cause)
