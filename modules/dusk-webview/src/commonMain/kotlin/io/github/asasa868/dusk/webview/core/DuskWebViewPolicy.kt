/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 冻结网页安全策略，拒绝本地文件、未知协议、混合内容与证书放行。
 */
package io.github.asasa868.dusk.webview.core

/** 算法暗色策略。 */
public enum class DuskWebViewDarkMode { NONE, ALGORITHMIC }

/** SSL 错误处置结论，框架永不返回放行。 */
public enum class DuskSslDecision { CANCEL, PROCEED }

/** 已解析的网络地址片段；只接受 http/https 且不含用户信息。 */
internal data class ParsedUrl(val scheme: String, val host: String, val port: Int?, val rest: String) {
    val origin: String get() = scheme + "://" + host + (port?.takeIf { it != defaultPort(scheme) }?.let { ":" + it } ?: "")

    companion object {
        internal fun defaultPort(scheme: String): Int = if (scheme == "https") 443 else 80
        fun parse(raw: String): ParsedUrl? {
            if (raw.isEmpty() || raw != raw.trim()) return null
            if (raw.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f || it == '\\' }) return null
            val schemeEnd = raw.indexOf("://")
            if (schemeEnd <= 0) return null
            val scheme = raw.substring(0, schemeEnd).lowercase()
            if (scheme != "https" && scheme != "http") return null
            val rest = raw.substring(schemeEnd + 3)
            if (rest.isEmpty()) return null
            val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
            val authority = rest.substring(0, authorityEnd)
            if (authority.isEmpty() || '@' in authority) return null
            val colon = authority.indexOf(':')
            val hostRaw = if (colon >= 0) authority.substring(0, colon) else authority
            val port = if (colon >= 0) {
                val portText = authority.substring(colon + 1)
                if (portText.isEmpty() || portText.length > 5 || !portText.all { it in '0'..'9' }) return null
                portText.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            } else null
            if (hostRaw.isEmpty() || hostRaw.any { it == '[' || it == ']' || it == ':' }) return null
            val host = hostRaw.lowercase()
            if (!validHostName(host)) return null
            return ParsedUrl(scheme, host, port, rest.substring(authorityEnd))
        }

        private fun validHostName(host: String): Boolean = host.length in 1..253 &&
            host.split('.').all { label -> label.length in 1..63 && label.first() != '-' && label.last() != '-' &&
                label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' } }
    }
}

/** 平台无关的网页安全策略契约。 */
public interface WebPolicy {
    /** 允许加载的网络协议集合。 */
    public val allowedSchemes: Set<String>
    /** 单次加载超时秒数。 */
    public val timeoutSeconds: Long
    /** 算法暗色策略。 */
    public val darkMode: DuskWebViewDarkMode
    /** 多进程数据目录后缀。 */
    public val dataDirectorySuffix: String?

    /** 校验完整地址，拒绝空串、空白、用户信息和非白名单协议。 */
    public fun isUrlAllowed(url: String): Boolean

    /** 校验能否嵌入页面；https 页面不得嵌入 http 子页。 */
    public fun allowsEmbedded(parentUrl: String, url: String): Boolean {
        if (!isUrlAllowed(url)) return false
        val parent = ParsedUrl.parse(parentUrl) ?: return false
        val child = ParsedUrl.parse(url) ?: return false
        return !(parent.scheme == "https" && child.scheme == "http")
    }

    /** 证书错误一律取消，不允许宿主绕过。 */
    public fun sslErrorDecision(url: String, primaryError: Int): DuskSslDecision

    /** 系统深色时是否启用官方算法暗色。 */
    public fun shouldAlgorithmicDarken(systemDark: Boolean): Boolean
}

/** 不可变的网页协议安全策略。 */
public class DuskWebViewPolicy(
    allowedSchemes: Set<String> = setOf("https", "http"),
    override val timeoutSeconds: Long = 20L,
    override val darkMode: DuskWebViewDarkMode = DuskWebViewDarkMode.ALGORITHMIC,
    dataDirectorySuffix: String? = null,
) : WebPolicy {
    override val allowedSchemes: Set<String> = allowedSchemes.map { it.lowercase() }.toSet()
    override val dataDirectorySuffix: String? = dataDirectorySuffix?.also { suffix ->
        require(suffix.isNotBlank()) { "数据目录后缀不得为空字符串" }
        require('/' !in suffix && '\\' !in suffix) { "数据目录后缀不得包含路径分隔符" }
    }

    init {
        require(timeoutSeconds > 0L) { "超时必须大于零" }
        require(this.allowedSchemes.all { it == "https" || it == "http" }) { "仅允许安全的网络协议" }
    }

    override fun isUrlAllowed(url: String): Boolean {
        val parsed = ParsedUrl.parse(url) ?: return false
        return parsed.scheme in allowedSchemes
    }

    override fun sslErrorDecision(url: String, primaryError: Int): DuskSslDecision = DuskSslDecision.CANCEL
    override fun shouldAlgorithmicDarken(systemDark: Boolean): Boolean =
        systemDark && darkMode == DuskWebViewDarkMode.ALGORITHMIC
}

/** 插件配置；冻结后转为不可变策略。 */
public data class WebViewConfig(
    public val allowedSchemes: Set<String> = setOf("https", "http"),
    public val timeoutSeconds: Long = 20L,
    public val darkMode: DuskWebViewDarkMode = DuskWebViewDarkMode.ALGORITHMIC,
    public val dataDirectorySuffix: String? = null,
) {
    /** 冻结为策略并完成参数校验。 */
    public fun snapshot(): DuskWebViewPolicy = DuskWebViewPolicy(
        allowedSchemes = allowedSchemes.toSet(),
        timeoutSeconds = timeoutSeconds,
        darkMode = darkMode,
        dataDirectorySuffix = dataDirectorySuffix,
    )
}
