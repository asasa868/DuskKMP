/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description H5 目的地按本地与远端主机许可交集判定，拦截、外开与桥接转 R05 各有明确结果，外开不携带桥。
 */
package io.github.asasa868.dusk.navigation.h5

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.asasa868.dusk.core.Outcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** H5 地址判定结论。 */
public enum class DuskH5Decision { ALLOW, BLOCKED, OPEN_EXTERNAL }

/** H5 页面产生的结果，覆盖拦截、外开、桥接导航与回传。 */
public sealed interface DuskH5Outcome {
    public data class Blocked(public val url: String) : DuskH5Outcome
    public data class ExternalOpened(public val url: String, public val result: Outcome<Unit>) : DuskH5Outcome
    public data class Bridged(public val payload: String, public val accepted: Boolean) : DuskH5Outcome
    public data class Finished(public val key: String, public val accepted: Boolean) : DuskH5Outcome
    public data class Ignored(public val type: String, public val reason: String) : DuskH5Outcome
}

/** 宿主为 H5 目的地注入的导航、外开与容器能力。 */
public interface WebHost {
    /** 本地配置允许的 H5 主机集合。 */
    public val localHosts: Set<String>
    /** 当前远端配置启用的 H5 主机集合；空值表示未启用远端配置。 */
    public val remoteHosts: Set<String>? get() = null
    /** 执行 R05 页面指令。 */
    public fun navigateByPayload(payload: String): Boolean
    /** 回传 R02 结果。 */
    public fun finish(key: String, payload: String): Boolean
    /** 执行 V04 外部浏览器打开。 */
    public fun openExternal(url: String): Outcome<Unit>
    /** 渲染通过许可的可信网页容器（V01–V03）。 */
    @Composable public fun WebContent(url: String, policy: ExternalPolicy, allowedHosts: Set<String>, bridge: DuskH5Bridge)
    /** 宿主观察结果。 */
    public fun onOutcome(outcome: DuskH5Outcome) {}
}

/** 主机许可交集与地址判定。 */
public object DuskH5Access {
    /** 本地集合与远端启用集合取交集；远端为未配置时返回本地集合。 */
    public fun effectiveHosts(local: Set<String>, remote: Set<String>?): Set<String> {
        val normalizedLocal = local.mapNotNull(::normalize).toSet()
        if (remote == null) return normalizedLocal
        val normalizedRemote = remote.mapNotNull(::normalize).toSet()
        return normalizedLocal.intersect(normalizedRemote)
    }

    /** 结合有效主机集合与外部策略判定地址去向。 */
    public fun decide(url: String, policy: ExternalPolicy, hosts: Set<String>): DuskH5Decision {
        val host = httpsHost(url) ?: return DuskH5Decision.BLOCKED
        return when {
            host in hosts -> DuskH5Decision.ALLOW
            policy == ExternalPolicy.OPEN_EXTERNAL -> DuskH5Decision.OPEN_EXTERNAL
            else -> DuskH5Decision.BLOCKED
        }
    }

    private fun normalize(raw: String): String? {
        val value = raw.trim().lowercase()
        return value.takeIf(::validHost)
    }
}

/** H5 页面桥：只把可信页消息转交 R05 页面指令与 R02 结果回传。 */
public class DuskH5Bridge internal constructor(
    private val navigateTo: (String) -> Boolean,
    private val finishTo: (String, String) -> Boolean,
    private val report: (DuskH5Outcome) -> Unit = {},
) {
    /** 页面请求按页面指令跳转。 */
    public fun navigate(payload: String): Boolean {
        val accepted = runCatching { navigateTo(payload) }.getOrDefault(false)
        report(DuskH5Outcome.Bridged(payload, accepted))
        return accepted
    }

    /** 页面结束并回传结果。 */
    public fun finish(key: String, payload: String): Boolean {
        val accepted = runCatching { finishTo(key, payload) }.getOrDefault(false)
        report(DuskH5Outcome.Finished(key, accepted))
        return accepted
    }

    /** 处理一条桥消息并返回 JSON 响应。 */
    public fun handleMessage(type: String, payload: String?): String = when (type) {
        MESSAGE_NAVIGATE -> {
            val accepted = payload != null && navigate(payload)
            if (payload == null) report(DuskH5Outcome.Ignored(type, "missing_payload"))
            if (accepted) """{"ok":true}""" else """{"ok":false}"""
        }
        MESSAGE_FINISH -> {
            val parsed = payload?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() } as? JsonObject
            val key = (parsed?.get("key") as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (parsed == null || key == null) {
                report(DuskH5Outcome.Ignored(type, "invalid_payload"))
                """{"ok":false}"""
            } else {
                val result = parsed["payload"]?.let { element ->
                    if (element is JsonPrimitive && element.isString) element.content else element.toString()
                }.orEmpty()
                val accepted = finish(key, result)
                if (accepted) """{"ok":true}""" else """{"ok":false}"""
            }
        }
        else -> {
            report(DuskH5Outcome.Ignored(type, "unknown_type"))
            """{"ok":false}"""
        }
    }

    public companion object {
        /** 页面导航消息类型。 */
        public const val MESSAGE_NAVIGATE: String = "dusk.navigate"
        /** 页面结束回传消息类型。 */
        public const val MESSAGE_FINISH: String = "dusk.finish"
        private val json = Json { ignoreUnknownKeys = false; explicitNulls = false }
    }
}

/** 目的地判定与一次性结果分发，供组合层与单元测试共用。 */
internal class DuskH5Session(private val route: DuskH5Route, private val host: WebHost) {
    val hosts: Set<String> = DuskH5Access.effectiveHosts(host.localHosts, host.remoteHosts)
    val decision: DuskH5Decision = DuskH5Access.decide(route.url, route.policy, hosts)

    /** 非可信地址只产生拦截或外开结果，外开分支不创建桥。 */
    fun dispatch(): DuskH5Outcome? = when (decision) {
        DuskH5Decision.ALLOW -> null
        DuskH5Decision.BLOCKED -> DuskH5Outcome.Blocked(route.url)
        DuskH5Decision.OPEN_EXTERNAL -> DuskH5Outcome.ExternalOpened(route.url, host.openExternal(route.url))
    }?.also(host::onOutcome)

    /** 仅可信地址获得桥。 */
    fun bridge(): DuskH5Bridge? = if (decision == DuskH5Decision.ALLOW) {
        DuskH5Bridge(host::navigateByPayload, host::finish, host::onOutcome)
    } else null
}

/** H5 一等目的地。 */
@Composable
public fun DuskH5Destination(
    route: DuskH5Route,
    host: WebHost,
    modifier: Modifier = Modifier,
    onOutcome: (DuskH5Outcome) -> Unit = {},
) {
    val session = remember(route, host, host.localHosts, host.remoteHosts) { DuskH5Session(route, host) }
    LaunchedEffect(session) { session.dispatch()?.let(onOutcome) }
    val bridge = remember(session) { session.bridge() }
    if (session.decision == DuskH5Decision.ALLOW && bridge != null) {
        host.WebContent(route.url, route.policy, session.hosts, bridge)
    } else {
        Box(modifier.fillMaxSize()) {
            BasicText(if (session.decision == DuskH5Decision.OPEN_EXTERNAL) "已交由外部浏览器打开" else "该页面不在允许的 H5 主机白名单内")
        }
    }
}
