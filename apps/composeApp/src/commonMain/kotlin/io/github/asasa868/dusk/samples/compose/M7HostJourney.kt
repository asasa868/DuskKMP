/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 13:00"
 * @version 0.1.0-alpha01
 * @description 宿主级网页容器与推送验收：激活前零注册、重复点击、注销断流与 H5 桥接回传。
 */
package io.github.asasa868.dusk.samples.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.plugin.DuskHost
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.ProcessRole
import io.github.asasa868.dusk.navigation.h5.DuskH5Access
import io.github.asasa868.dusk.navigation.h5.DuskH5Bridge
import io.github.asasa868.dusk.navigation.h5.DuskH5Destination
import io.github.asasa868.dusk.navigation.h5.DuskH5Outcome
import io.github.asasa868.dusk.navigation.h5.ExternalPolicy
import io.github.asasa868.dusk.navigation.h5.WebHost
import io.github.asasa868.dusk.navigation.route.DuskRoute
import io.github.asasa868.dusk.push.DuskPush
import io.github.asasa868.dusk.push.adapter.DuskPushChannelAdapter
import io.github.asasa868.dusk.push.client.PushChannelStatus
import io.github.asasa868.dusk.push.event.DuskPushMessage
import io.github.asasa868.dusk.push.plugin.PushConfig
import io.github.asasa868.dusk.push.plugin.PushPlugin
import io.github.asasa868.dusk.webview.bridge.DuskJsBridge
import io.github.asasa868.dusk.webview.core.DuskSslDecision
import io.github.asasa868.dusk.webview.core.DuskWebViewPolicy
import io.github.asasa868.dusk.webview.core.DuskWebViews
import io.github.asasa868.dusk.webview.tabs.DuskCustomTabs
import io.github.asasa868.dusk.webview.tabs.WebOpener
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** 宿主验收用模拟通道，记录实际注册、令牌读取、消息与点击事件。 */
private class M7SimAdapter(override val id: String) : DuskPushChannelAdapter {
    private val tokenState = MutableStateFlow<String?>(null)
    private val messageFlow = MutableSharedFlow<DuskPushMessage>(extraBufferCapacity = 16)
    private val clickFlow = MutableSharedFlow<DuskPushMessage>(extraBufferCapacity = 16)
    var registerCalls: Int = 0
    var unregisterCalls: Int = 0
    var tokenGets: Int = 0

    override val token: StateFlow<String?>
        get() {
            tokenGets++
            return tokenState
        }
    override val messages: SharedFlow<DuskPushMessage> = messageFlow
    override val clicks: SharedFlow<DuskPushMessage> = clickFlow

    override suspend fun register() {
        registerCalls++
        tokenState.value = "token-" + id
    }

    override suspend fun unregister() {
        unregisterCalls++
        tokenState.value = null
    }

    suspend fun sendMessage(message: DuskPushMessage) { messageFlow.emit(message) }
    suspend fun sendClick(message: DuskPushMessage) { clickFlow.emit(message) }
}

private fun failureCode(result: Outcome<*>): String = when (result) {
    is Outcome.Failure -> result.failure.code
    is Outcome.Unsupported -> result.reason
    else -> "ok"
}

/**
 * 执行宿主公共验收并逐行输出 `DuskM7` 事件。
 * @param log 日志输出回调，三端分别写入 logcat、控制台或浏览器控制台。
 * @param host 需要转交的平台宿主对象，桌面为空，安卓为应用上下文。
 */
public suspend fun m7HostJourney(log: (String) -> Unit, host: Any? = null) {
    val client = DuskPush.client()
    check(!client.active.value) { "共享推送客户端已处于激活态" }
    val routed = mutableListOf<String>()
    val queued = M7SimAdapter("sim")
    val direct = M7SimAdapter("direct")
    var queuedCreated = 0
    client.enqueue("sim") {
        queuedCreated++
        queued
    }
    client.register(direct)
    check(queuedCreated == 0 && queued.registerCalls == 0 && queued.tokenGets == 0 &&
        direct.registerCalls == 0 && direct.tokenGets == 0)
    log("DuskM7 preActivation create=0 register=0 tokenReads=0")
    val host = DuskHost(ProcessRole.MAIN)
    try {
        host.initialize(plan = PluginPlan().apply {
            install(PushPlugin, PushConfig(router = { uri ->
                routed += uri
                true
            }, host = host))
        })
        check(!client.active.value && queuedCreated == 0 && queued.registerCalls == 0 &&
            direct.registerCalls == 0 && client.channels.value["sim"] == PushChannelStatus.PENDING)
        val activation = host.activateDeferred()
        check(activation.success)
        withTimeout(8000) {
            client.channels.first {
                it["sim"] == PushChannelStatus.REGISTERED && it["direct"] == PushChannelStatus.REGISTERED
            }
        }
        withTimeout(8000) { client.tokens.first { it["sim"] == "token-sim" && it["direct"] == "token-direct" } }
        check(queuedCreated == 1 && queued.registerCalls == 1 && direct.registerCalls == 1)
        log("DuskM7 activated create=1 register=1 token=token-sim")
        val duplicate = M7SimAdapter("sim")
        client.register(duplicate)
        check(duplicate.registerCalls == 0 && queued.registerCalls == 1)
        log("DuskM7 duplicate register=1")
        var receivedMessage = false
        coroutineScope {
            val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                client.messages.collect { if (it.channelId == "sim" && it.title == "m7") receivedMessage = true }
            }
            try {
                withTimeout(3000) {
                    queued.sendMessage(DuskPushMessage("sim", title = "m7", body = "demo"))
                    while (!receivedMessage) delay(10)
                }
            } finally {
                collector.cancel()
            }
        }
        val click = DuskPushMessage("sim", clickUri = "dusk://push/one")
        withTimeout(3000) {
            queued.sendClick(click)
            while (routed.size < 1) delay(10)
        }
        log("DuskM7 click routed=" + routed.size)
        withTimeout(3000) {
            queued.sendClick(click)
            while (routed.size < 2) delay(10)
        }
        log("DuskM7 repeatClick routed=" + routed.size + " message=1")
        client.unregister("sim")
        check(queued.unregisterCalls == 1 && "sim" !in client.tokens.value &&
            client.channels.value["sim"] == PushChannelStatus.UNREGISTERED)
        queued.sendClick(DuskPushMessage("sim", clickUri = "dusk://push/after"))
        delay(250)
        check(routed.size == 2)
        log("DuskM7 unregister unregister=1 token=none routed=" + routed.size)
    } finally {
        host.close()
    }
    val policy = DuskWebViewPolicy(allowedSchemes = setOf("https"), timeoutSeconds = 5)
    val embedding = DuskWebViews.embedding()
    val allowed = policy.isUrlAllowed("https://example.com/page")
    val blockedFile = policy.isUrlAllowed("file:///etc/passwd")
    val blockedMixed = !policy.allowsEmbedded("https://example.com", "http://example.com")
    val sslChoose = policy.sslErrorDecision("https://example.com", -1) == DuskSslDecision.CANCEL
    log("DuskM7 webview embedding=" + embedding.state + ":" + (embedding.reason ?: "none") +
        " allowed=$allowed blockedFile=$blockedFile mixed=$blockedMixed sslCancel=$sslChoose")
    val disabled = DuskCustomTabs(policy = policy, disabled = true, opener = WebOpener { Outcome.Value(Unit) })
        .open("https://example.com")
    val blocked = DuskCustomTabs(policy = policy, opener = WebOpener { Outcome.Value(Unit) })
        .open("http://example.com")
    check(failureCode(disabled) == "external_browser_disabled" && failureCode(blocked) == "url_blocked")
    log("DuskM7 external disabled=" + failureCode(disabled) + " blocked=" + failureCode(blocked))
    val effective = DuskH5Access.effectiveHosts(
        setOf("app.example.com", "second.example.com"), setOf("app.example.com"),
    )
    val blockedDecision = DuskH5Access.decide("https://evil.example.com/x", ExternalPolicy.BLOCK, effective)
    val externalDecision = DuskH5Access.decide("https://outside.example.com/x", ExternalPolicy.OPEN_EXTERNAL, effective)
    val allowDecision = DuskH5Access.decide("https://app.example.com/h5", ExternalPolicy.BLOCK, effective)
    check(effective == setOf("app.example.com") && blockedDecision.name == "BLOCKED" &&
        externalDecision.name == "OPEN_EXTERNAL" && allowDecision.name == "ALLOW")
    log("DuskM7 h5 hosts=app.example.com blocked=$blockedDecision external=$externalDecision allow=$allowDecision")
}

/** H5 目的地宿主探针：由可信页桥触发一次 R05 跳转与一次 R02 回传后通知完成。 */
@Composable
public fun M7H5Probe(log: (String) -> Unit, onComplete: () -> Unit) {
    var dispatched = false
    val host = remember {
        object : WebHost {
            val navigated = mutableListOf<String>()
            val finished = mutableListOf<Pair<String, String>>()
            override val localHosts: Set<String> = setOf("app.example.com")
            override val remoteHosts: Set<String>? = setOf("app.example.com")
            override fun navigateByPayload(payload: String): Boolean {
                navigated += payload
                log("DuskM7 h5 nav payload=$payload")
                return true
            }
            override fun finish(key: String, payload: String): Boolean {
                finished += key to payload
                log("DuskM7 h5 finish key=$key payload=$payload")
                return true
            }
            override fun openExternal(url: String): Outcome<Unit> =
                Outcome.Failure(DuskFailure("外部浏览器已禁用", "external_browser_disabled"))
            override fun onOutcome(outcome: DuskH5Outcome) {
                log("DuskM7 h5 outcome=" + outcome::class.simpleName)
            }
            @Composable override fun WebContent(
                url: String,
                policy: ExternalPolicy,
                allowedHosts: Set<String>,
                bridge: DuskH5Bridge,
            ) {
                if (!dispatched) {
                    dispatched = true
                    val nav = bridge.handleMessage(DuskH5Bridge.MESSAGE_NAVIGATE, """{"page":"detail"}""")
                    val fin = bridge.handleMessage(
                        DuskH5Bridge.MESSAGE_FINISH, """{"key":"entry","payload":"ok"}""",
                    )
                    log("DuskM7 h5 bridge nav=$nav finish=$fin")
                }
                Box(Modifier.fillMaxSize()) { Text("H5 " + url + " hosts=" + allowedHosts.size + " " + policy.name) }
            }
        }
    }
    DisposableEffect(host) {
        onDispose { log("DuskM7 h5 disposed navigated=" + host.navigated.size + " finished=" + host.finished.size) }
    }
    LaunchedEffect(host) {
        delay(100)
        log("DuskM7 h5 decision=ALLOW complete=" + (host.navigated.size == 1 && host.finished.size == 1))
        onComplete()
    }
    DuskH5Destination(
        route = DuskRoute.Web("https://app.example.com/h5", ExternalPolicy.BLOCK),
        host = host,
        onOutcome = { host.onOutcome(it) },
    )
}
