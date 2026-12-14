package io.github.asasa868.dusk.network

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.content.OutgoingContent
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import kotlinx.coroutines.CancellationException

/**
 * 显式列出的 HTTPS 备地址；默认不向备地址转发认证类请求头。
 *
 * 一次请求的总预算由 [NetworkConfiguration.requestTimeoutMillis] 决定。默认套接字与请求超时同为 15 秒，
 * 读超时可能耗尽整个预算而无法切换备地址；需要套接字级容灾时应显式调低 socketTimeoutMillis，
 * 或调高 requestTimeoutMillis，为单次尝试留出切换余量。
 */
public data class DuskFailoverPolicy(
    public val backupBaseUrls: List<String>,
    public val maxAttempts: Int = backupBaseUrls.size + 1,
    public val forwardSensitiveHeaders: Set<String> = emptySet(),
)

private val sensitiveHeaders = setOf(
    HttpHeaders.Authorization.lowercase(),
    HttpHeaders.Cookie.lowercase(),
)

/** 认证类头按名称片段识别；自定义 X-Api-Key、X-Auth-Token 等同样不得隐式转发到备地址。 */
private val credentialSegments = setOf(
    "authorization", "cookie", "token", "secret", "password", "credential", "credentials",
    "apikey", "key", "session", "auth",
)

internal fun isCredentialHeader(name: String): Boolean {
    val normalized = name.lowercase()
    if (normalized == "proxy-authorization") return true
    return normalized.split('-', '_', '.', ' ').any { it in credentialSegments }
}

internal fun validateFailover(configuration: NetworkConfiguration, policy: DuskFailoverPolicy) {
    val primary = Url(configuration.baseUrl)
    require(primary.protocol == URLProtocol.HTTPS) { "域名容灾仅允许 HTTPS 主地址" }
    require(!configuration.allowInsecureHttp) { "启用域名容灾时不能允许明文 HTTP" }
    require(configuration.client == null && configuration.clientFactory == null && configuration.configureClient == null) {
        "域名容灾仅允许默认平台客户端，以固定 TLS 与重定向行为"
    }
    require(policy.backupBaseUrls.isNotEmpty()) { "域名容灾至少需要一个明确备地址" }
    require(policy.maxAttempts in 2..(policy.backupBaseUrls.size + 1)) {
        "容灾尝试次数必须包含主地址且不能超过备地址数量"
    }
    val primaryOrigin = origin(primary)
    val backupOrigins = mutableSetOf<String>()
    policy.backupBaseUrls.forEach { address ->
        val backup = Url(address)
        require(backup.protocol == URLProtocol.HTTPS) { "备地址必须使用 HTTPS" }
        require(backup.host.isNotBlank() && backup.user.isNullOrEmpty() && backup.password.isNullOrEmpty()) {
            "备地址不能包含凭据"
        }
        require(backup.encodedPath.isEmpty() || backup.encodedPath == "/") { "备地址只能配置来源，不得配置路径前缀" }
        require(backup.parameters.isEmpty() && backup.fragment.isEmpty()) { "备地址不能包含查询或片段" }
        val backupOrigin = origin(backup)
        require(backupOrigin != primaryOrigin && backupOrigins.add(backupOrigin)) { "备地址来源必须唯一且不同于主地址" }
    }
    val forwarded = policy.forwardSensitiveHeaders.map { it.lowercase() }.toSet()
    require(forwarded.all { it in sensitiveHeaders }) { "仅能显式授权转发 Authorization 或 Cookie" }
}

internal fun installDomainFailover(client: HttpClient, primaryBaseUrl: String, policy: DuskFailoverPolicy) {
    val primary = Url(primaryBaseUrl)
    val backups = policy.backupBaseUrls.take(policy.maxAttempts - 1).map(::Url)
    val forwarded = policy.forwardSensitiveHeaders.map { it.lowercase() }.toSet()
    client.plugin(HttpSend).intercept { original ->
        val frozen = original
        require(
            frozen.url.protocol == URLProtocol.HTTPS &&
                frozen.url.host.equals(primary.host, ignoreCase = true) &&
                frozen.url.build().port == primary.port,
        ) { "启用域名容灾时请求来源必须保持为已配置的 HTTPS 主地址" }
        if (!isRetryEligible(frozen, primary)) return@intercept execute(frozen)

        var lastFailure: Throwable? = null
        val destinations = listOf<Url?>(null) + backups
        for (destination in destinations) {
            val attempt = frozen
            if (destination != null) {
                attempt.url.protocol = destination.protocol
                attempt.url.host = destination.host
                attempt.url.port = destination.port
                attempt.headers.remove(HttpHeaders.Host)
                attempt.headers.remove("Proxy-Authorization")
                for (name in attempt.headers.names().toList()) {
                    if (isCredentialHeader(name) && name.lowercase() !in forwarded) attempt.headers.remove(name)
                }
            }
            try {
                return@intercept execute(attempt)
            } catch (failure: Throwable) {
                if (failure is CancellationException) throw failure
                if (!failure.isTimeoutFailure()) throw failure
                lastFailure = failure
            }
        }
        throw checkNotNull(lastFailure)
    }
}

private fun isRetryEligible(request: HttpRequestBuilder, primary: Url): Boolean =
    request.isBodylessReadRequest() &&
        request.url.protocol == URLProtocol.HTTPS &&
        request.url.host.equals(primary.host, ignoreCase = true) &&
        request.url.build().port == primary.port

/** 只有无请求体的读取请求可以安全重放，避免改变编码请求或重复业务副作用。 */
internal fun HttpRequestBuilder.isBodylessReadRequest(): Boolean =
    (method == HttpMethod.Get || method == HttpMethod.Head) && body is OutgoingContent.NoContent

/** 仅三类可识别的超时失败参与重放；TLS、DNS、取消与业务失败保持原语义。 */
internal fun Throwable.isTimeoutFailure(): Boolean =
    this is ConnectTimeoutException || this is SocketTimeoutException || this is HttpRequestTimeoutException

private fun origin(url: Url): String =
    url.protocol.name.lowercase() + "://" + url.host.lowercase() + ":" + url.port
