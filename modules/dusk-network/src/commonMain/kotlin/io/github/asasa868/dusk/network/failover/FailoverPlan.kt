/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:47"
 * @version 0.1.0-alpha01
 * @description 按来源独立熔断，只重放冻结后可证明安全的请求。
 */
package io.github.asasa868.dusk.network.failover

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.network.*
import io.ktor.client.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import kotlin.time.TimeSource

public data class FailoverPlan(
    val backups: List<String>, val cooldownMs: Long = 60_000, val probeMs: Long = 30_000,
    val maxAttempts: Int = 2, val idempotencyHeader: String = "Idempotency-Key",
    val replayWrites: Boolean = false, val authorizationOrigins: Set<String> = emptySet(),
) {
    init {
        require(cooldownMs > 0 && probeMs > 0 && maxAttempts in 1..100)
        require(idempotencyHeader.matches(Regex("[A-Za-z0-9-]+")) &&
            (idempotencyHeader.equals("Idempotency-Key", true) || !isCredentialHeader(idempotencyHeader)))
    }
}

public data class ResilienceConfig(
    val network: NetworkConfiguration, val plan: FailoverPlan,
    val cookiesFor: (suspend (Url) -> String?)? = null,
)

private fun Url.origin(): String = protocol.name + "://" + host.lowercase() + ":" + port

public object NetworkWithResilience : DuskPlugin<ResilienceConfig, DuskNetwork> {
    override val key: ServiceKey<DuskNetwork> = Network.key
    override fun freeze(configuration: ResilienceConfig): ResilienceConfig = configuration.copy(
        plan = configuration.plan.run { copy(backups = backups.toList(), authorizationOrigins = authorizationOrigins.toSet()) },
    )
    override fun validate(configuration: ResilienceConfig) {
        val network = configuration.network
        Network.validate(network)
        val plan = configuration.plan
        if (plan.backups.isEmpty()) return
        require(!network.allowInsecureHttp && network.client == null && network.configureClient == null && network.clientFactory == null)
        val origins = mutableSetOf(Url(network.baseUrl).origin())
        plan.backups.forEach {
            Network.validate(NetworkConfiguration(it))
            require(origins.add(Url(it).origin()))
        }
        plan.authorizationOrigins.forEach {
            val url = Url(it)
            Network.validate(NetworkConfiguration(it))
            require(url.encodedPath in setOf("", "/") && url.origin() in origins)
        }
    }
    override suspend fun create(context: DuskContext, configuration: ResilienceConfig): ResourceBinding<DuskNetwork> {
        if (configuration.plan.backups.isEmpty()) return Network.create(context, configuration.network)
        val network = configuration.network.copy(configureClient = { followRedirects = false })
        return createNetwork(context, network, null, null) { installResilience(it, configuration) }
    }
}

internal expect fun connectionFailure(error: Throwable): Boolean

internal class Circuit(private val plan: FailoverPlan) {
    private val gate = Mutex()
    private var retryAt: Long? = null
    private var probing = false
    private var version = 0L

    suspend fun acquire(now: Long): Long? = gate.withLock {
        retryAt?.let {
            if (probing || now < it) return@withLock null
            probing = true
        }
        version
    }

    suspend fun finish(ticket: Long, now: Long, failed: Boolean?) = withContext(NonCancellable) {
        gate.withLock {
            if (ticket == version && (failed == true || probing)) {
                retryAt = if (failed == false) null else now + if (probing) plan.probeMs else plan.cooldownMs
                probing = false
                version++
            }
        }
    }
}

@OptIn(io.ktor.utils.io.InternalAPI::class)
internal fun installResilience(client: HttpClient, config: ResilienceConfig) {
    val plan = config.plan
    val start = TimeSource.Monotonic.markNow()
    val primary = Url(config.network.baseUrl)
    val targets = listOf(primary) + plan.backups.map(::Url)
    val gates = targets.map { Circuit(plan) }
    val allowed = plan.authorizationOrigins.map { Url(it).origin() }.toSet()
    client.plugin(HttpSend).intercept { original ->
        val source = original.url.build()
        require(source.origin() == primary.origin() && source.user == null && source.password == null)
        val body = original.body
        val repeatable = body is OutgoingContent.NoContent || body is OutgoingContent.ByteArrayContent
        val replay = original.isBodylessReadRequest() || (plan.replayWrites && repeatable &&
            !original.headers[plan.idempotencyHeader].isNullOrBlank())
        var attempts = 0
        var last: Throwable? = null
        for ((index, target) in targets.withIndex()) {
            if (attempts >= plan.maxAttempts || index > 0 && !replay) break
            val gate = gates[index]
            val ticket = gate.acquire(start.elapsedNow().inWholeMilliseconds) ?: continue
            var failed: Boolean? = null
            try {
                val request = HttpRequestBuilder().takeFromWithExecutionContext(original)
                if (index > 0) {
                    request.url.host = target.host
                    request.url.port = target.port
                    request.url.encodedPath = target.encodedPath.trimEnd('/') + source.encodedPath
                    for (name in request.headers.names().toList()) {
                        if (name.equals(plan.idempotencyHeader, true)) continue
                        if (name.equals(HttpHeaders.Authorization, true) && target.origin() in allowed) continue
                        if (isCredentialHeader(name)) request.headers.remove(name)
                    }
                }
                request.headers.remove(HttpHeaders.Host)
                request.headers[HttpHeaders.CacheControl] = "no-store"
                config.cookiesFor?.let { resolve ->
                    request.headers.remove(HttpHeaders.Cookie)
                    resolve(request.url.build())?.let { request.headers[HttpHeaders.Cookie] = it }
                }
                attempts++
                try {
                    val call = execute(request)
                    failed = false
                    return@intercept call
                } catch (error: Exception) {
                    currentCoroutineContext().ensureActive()
                    if (error is CancellationException || !error.isTimeoutFailure() && !connectionFailure(error)) throw error
                    failed = true
                    last = error
                }
            } finally { gate.finish(ticket, start.elapsedNow().inWholeMilliseconds, failed) }
        }
        throw last ?: NetworkException(DuskFailure("来源冷却中", "network_circuit_open", FailureCategory.TRANSPORT))
    }
}
