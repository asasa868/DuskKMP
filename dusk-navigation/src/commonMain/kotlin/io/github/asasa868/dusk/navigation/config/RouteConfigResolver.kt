/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:31"
 * @version 0.1.0-alpha01
 * @description 按版本和可用性选择配置并记录回退原因。
 */
package io.github.asasa868.dusk.navigation.config

import io.github.asasa868.dusk.core.KeyValueStore
import io.github.asasa868.dusk.navigation.deeplink.DuskDeepLink
import io.github.asasa868.dusk.navigation.h5.*
import io.github.asasa868.dusk.navigation.route.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import kotlin.time.Clock

/** 宿主负责来源认证和传输。 */
public fun interface RouteConfigSource {
    /** 无新配置时返回空。 */
    public suspend fun fetch(): String?
}

/** 每项规则只能收紧本地许可。 */
@Serializable
public data class RouteRule(
    public val id: String,
    public val enabled: Boolean = true,
    public val minAppVersion: Int = 1,
    public val deepLinks: List<String> = emptyList(),
    public val h5Hosts: List<String> = emptyList(),
)

/** 回退值为首页、忽略或安全网页地址。 */
@Serializable
public data class RouteConfig(public val version: Int, public val routes: List<RouteRule>, public val fallback: String = "ignore")
/** 生效配置的实际来源。 */
public enum class RouteOrigin { REMOTE, CACHE, DEFAULT }
/** 更新时间沿用首次成功写入时间。 */
public data class RouteConfigState(
    public val config: RouteConfig, public val origin: RouteOrigin, public val updatedAtMillis: Long,
    public val error: String? = null,
)

@Serializable
private data class SavedConfig(val schema: Int, val config: RouteConfig, val updatedAtMillis: Long)

/** 刷新互斥，写入失败时不发布尚未持久化的远端快照。 */
public class DuskRouteConfigResolver(
    defaults: RouteConfig,
    private val source: RouteConfigSource,
    private val cache: KeyValueStore,
    private val appVersion: Int,
    private val clock: Clock = Clock.System,
    private val cacheKey: String = "dusk.routes.v1",
) {
    private val gate = Mutex()
    private val builtin = validate(Json.decodeFromString<RouteConfig>(Json.encodeToString(defaults)))
    private val current = MutableStateFlow(RouteConfigState(builtin, RouteOrigin.DEFAULT, 0))
    public val state: StateFlow<RouteConfigState> = current.asStateFlow()

    private fun validate(config: RouteConfig): RouteConfig {
        require(appVersion > 0 && config.version > 0 && config.routes.any { it.enabled })
        require(config.routes.distinctBy { it.id }.size == config.routes.size)
        val patterns = mutableSetOf<String>()
        for (rule in config.routes) {
            require(validId(rule.id) && rule.minAppVersion > 0 && (!rule.enabled || rule.minAppVersion <= appVersion))
            require(rule.h5Hosts.all(::validHost))
            for (pattern in rule.deepLinks) {
                require(patterns.add(pattern))
                DuskDeepLink(pattern) { DuskRoute.Home }
            }
        }
        if (config.fallback !in setOf("home", "ignore")) {
            val host = requireNotNull(httpsHost(config.fallback))
            require(config.routes.any { it.enabled && host in it.h5Hosts })
        }
        return config
    }

    /** 缓存与远端均不可信，解析和校验共用同一入口。 */
    public suspend fun refresh(): RouteConfigState = gate.withLock {
        val errors = mutableListOf<String>()
        suspend fun <T> attempt(code: String, block: suspend () -> T): T? = try { block() }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { errors += code; null }
        val cached = attempt("cache_invalid") {
            cache.get(cacheKey)?.let { raw ->
                val saved = Json.decodeFromString<SavedConfig>(raw)
                require(saved.schema == 1 && saved.updatedAtMillis >= 0)
                RouteConfigState(validate(saved.config), RouteOrigin.CACHE, saved.updatedAtMillis)
            }
        }
        val last = current.value
        val fallback = if (last.origin != RouteOrigin.DEFAULT && (cached == null || last.config.version > cached.config.version)) last
            else cached ?: RouteConfigState(builtin, RouteOrigin.DEFAULT, 0)
        val raw = attempt("fetch_failed") { source.fetch() }
        val remote = raw?.let { attempt("remote_invalid") { validate(Json.decodeFromString<RouteConfig>(it)) } }
        val next = when {
            remote == null -> fallback
            fallback.origin != RouteOrigin.DEFAULT && remote.version < fallback.config.version -> {
                errors += "version_rollback"
                fallback
            }
            else -> attempt("cache_write_failed") {
                val now = clock.now().toEpochMilliseconds()
                cache.put(cacheKey, Json.encodeToString(SavedConfig(1, remote, now)))
                RouteConfigState(remote, RouteOrigin.REMOTE, now)
            } ?: fallback
        }
        next.copy(error = errors.takeIf { it.isNotEmpty() }?.joinToString(",")).also { current.value = it }
    }
}
