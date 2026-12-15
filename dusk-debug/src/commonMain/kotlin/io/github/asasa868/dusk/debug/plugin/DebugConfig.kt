/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:30"
 * @version 0.1.0-alpha01
 * @description 调试插件配置，显式声明构建类型、许可地址、容量与本地只读来源。
 */
package io.github.asasa868.dusk.debug.plugin

import io.github.asasa868.dusk.core.di.DuskDI
import io.github.asasa868.dusk.core.plugin.DuskHost
import io.github.asasa868.dusk.network.http.DuskNetworkDebugHooks
import io.github.asasa868.dusk.state.flags.FeatureFlags
import io.github.asasa868.dusk.storage.plugin.StorageRuntime
import io.github.asasa868.dusk.storage.room.DatabaseRegistry

/** 宿主必须显式传入实际构建类型；发布构建即使强制开启也保持禁用。 */
public enum class DebugBuild { DEBUG, RELEASE }

/** 调试面板与网络捕获配置；冻结时复制集合，服务引用按原实例读取。 */
public data class DebugConfig(
    public val enabled: Boolean = false,
    public val build: DebugBuild = DebugBuild.RELEASE,
    public val allowedBaseUrls: Set<String> = emptySet(),
    public val recordCapacity: Int = 200,
    public val previewBytes: Int = 1024,
    public val networkHooks: DuskNetworkDebugHooks? = null,
    public val storage: StorageRuntime? = null,
    public val databaseRegistry: DatabaseRegistry? = null,
    public val di: DuskDI? = null,
    public val flags: FeatureFlags? = null,
    public val host: DuskHost? = null,
)

internal object DebugUrlPolicy {
    private val schemePattern = Regex("^(https?)://.*$", RegexOption.IGNORE_CASE)

    /** 校验并规范化调试底板地址；拒绝凭据、查询、片段与控制字符。 */
    fun normalize(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty() || value != raw) return null
        if (value.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f || it == '\\' }) return null
        if (!schemePattern.matches(value)) return null
        if ('?' in value || '#' in value) return null
        val schemeEnd = value.indexOf("://")
        val scheme = value.substring(0, schemeEnd).lowercase()
        val rest = value.substring(schemeEnd + 3)
        if (rest.isEmpty()) return null
        val slash = rest.indexOf('/')
        val authority = if (slash < 0) rest else rest.substring(0, slash)
        val path = if (slash < 0) "" else rest.substring(slash)
        if (authority.isEmpty() || '@' in authority) return null
        val colon = authority.indexOf(':')
        val host = (if (colon < 0) authority else authority.substring(0, colon)).lowercase()
        if (host.isEmpty() || host.any { it == '[' || it == ']' || it == ':' }) return null
        val port = if (colon >= 0) {
            val text = authority.substring(colon + 1)
            if (text.isEmpty() || text.length > 5 || !text.all { it in '0'..'9' }) return null
            text.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        } else null
        val cleanPath = path.trimEnd('/')
        return scheme + "://" + host + (port?.let { ":" + it } ?: "") + cleanPath
    }

    /** 候选地址必须与许可列表某项完全相同，或位于其路径前缀之下。 */
    fun allowed(candidate: String, allowlist: Set<String>): Boolean =
        allowlist.any { entry -> candidate == entry || candidate.startsWith(entry + "/") }
}
