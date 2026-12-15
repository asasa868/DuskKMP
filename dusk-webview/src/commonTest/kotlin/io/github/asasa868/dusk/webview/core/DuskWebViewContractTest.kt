/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 核对策略拦截、来源与结构调整、控制器恢复和外部打开错误分支。
 */
package io.github.asasa868.dusk.webview.core

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.plugin.DuskHost
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.ProcessRole
import io.github.asasa868.dusk.webview.bridge.BridgeResult
import io.github.asasa868.dusk.webview.bridge.DuskJsBridge
import io.github.asasa868.dusk.webview.bridge.Origin
import io.github.asasa868.dusk.webview.bridge.WebMessage
import io.github.asasa868.dusk.webview.tabs.DuskCustomTabs
import io.github.asasa868.dusk.webview.tabs.WebOpener
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class DuskWebViewContractTest {
    @Test fun policyRejectsUnsafeSchemes() {
        val policy = DuskWebViewPolicy()
        assertTrue(policy.isUrlAllowed("https://example.com/a"))
        assertTrue(policy.isUrlAllowed("http://127.0.0.1:18891/x"))
        for (bad in listOf("", " https://example.com", "https://example.com ", "file:///etc/passwd",
            "javascript:alert(1)", "data:text/html,hi", "content://x", "https://user:pass@example.com/x",
            "https:///nohost", "about:blank", "https://example.com\\evil")) {
            assertFalse(policy.isUrlAllowed(bad), bad)
        }
        assertFalse(policy.allowsEmbedded("https://example.com", "http://a.example.com"))
        assertTrue(policy.allowsEmbedded("http://127.0.0.1:8080", "http://127.0.0.1:18891/x"))
        assertFalse(policy.allowsEmbedded("https://example.com", "file:///tmp/a"))
        assertEquals(DuskSslDecision.CANCEL, policy.sslErrorDecision("https://example.com", 3))
        assertTrue(DuskWebViewPolicy(darkMode = DuskWebViewDarkMode.ALGORITHMIC).shouldAlgorithmicDarken(true))
        assertFalse(DuskWebViewPolicy(darkMode = DuskWebViewDarkMode.NONE).shouldAlgorithmicDarken(true))
        assertFalse(policy.shouldAlgorithmicDarken(false))
        assertFailsWith<IllegalArgumentException> { DuskWebViewPolicy(allowedSchemes = setOf("file")) }
        assertFailsWith<IllegalArgumentException> { DuskWebViewPolicy(timeoutSeconds = 0) }
        assertFailsWith<IllegalArgumentException> { DuskWebViewPolicy(dataDirectorySuffix = "a/b") }
    }

    @Test fun bridgeValidatesOriginAndStructure() {
        val received = mutableListOf<WebMessage>()
        val bridge = DuskJsBridge(
            allowedOrigins = setOf(Origin("https://example.com"), Origin("https://example.com:8443")),
            handlers = mapOf("greet" to { message -> received += message; "收到" }),
        )
        assertEquals(BridgeResult.Handled("收到"), bridge.onMessage(Origin("https://example.com:8443/page"), """{"type":"greet","payload":"你好"}"""))
        assertEquals(listOf(WebMessage("greet", "你好")), received)
        for (origin in listOf("https://evil.example", "", "javascript:alert(1)", "file:///tmp/x", "https://user@example.com")) {
            assertIs<BridgeResult.RejectedOrigin>(bridge.onMessage(Origin(origin), """{"type":"greet"}"""), origin)
        }
        assertIs<BridgeResult.Malformed>(bridge.onMessage(Origin("https://example.com"), "not-json"))
        assertIs<BridgeResult.Malformed>(bridge.onMessage(Origin("https://example.com"), """{"type":"unknown"}"""))
        assertIs<BridgeResult.Malformed>(bridge.onMessage(Origin("https://example.com"), """{"type":"greet","extra":1}"""))
        assertIs<BridgeResult.Malformed>(bridge.onMessage(Origin("https://example.com"), """{"type":"BAD"}"""))
        assertIs<BridgeResult.Malformed>(bridge.onMessage(Origin("https://example.com"), "x".repeat(DuskJsBridge.MAX_MESSAGE_LENGTH + 1)))
        val failing = DuskJsBridge(setOf(Origin("https://example.com")), mapOf("boom" to { error("处理器失败") }))
        assertEquals("处理器失败", (failing.onMessage(Origin("https://example.com"), """{"type":"boom"}""") as BridgeResult.Malformed).reason)

        assertIs<Outcome.Failure>(bridge.send(WebMessage("ack", "x")))
        val sent = mutableListOf<WebMessage>()
        bridge.attachTransport(object : DuskJsBridgeTransport {
            override fun send(message: WebMessage): Outcome<Unit> { sent += message; return Outcome.Value(Unit) }
        })
        assertEquals(Outcome.Value(Unit), bridge.send(WebMessage("ack", "hello")))
        assertEquals(listOf(WebMessage("ack", "hello")), sent)
        assertIs<Outcome.Failure>(bridge.send(WebMessage("BAD", "x")))
        bridge.close()
        assertTrue(bridge.isClosed)
        assertIs<BridgeResult.RejectedOrigin>(bridge.onMessage(Origin("https://example.com"), """{"type":"greet"}"""))
        assertIs<Outcome.Failure>(bridge.send(WebMessage("ack", "x")))
        val noOrigins = DuskJsBridge(emptySet(), mapOf("greet" to { null }))
        assertIs<BridgeResult.RejectedOrigin>(noOrigins.onMessage(Origin("https://example.com"), """{"type":"greet"}"""))
        assertEquals("https://example.com", DuskJsBridge.normalizeOrigin("HTTPS://Example.COM/path"))
        assertEquals("http://127.0.0.1:8080", DuskJsBridge.normalizeOrigin("http://127.0.0.1:8080/x"))
        assertNull(DuskJsBridge.normalizeOrigin("about:blank"))
    }

    private class FakeHost : WebViewHost {
        val calls = mutableListOf<String>()
        var destroyed = false
        override fun loadUrl(url: String) { calls += "load:$url" }
        override fun reload() { calls += "reload" }
        override fun recreate() { calls += "recreate" }
        override fun detachClient() { calls += "detach" }
        override fun removeFromParent() { calls += "remove" }
        override fun destroy() { calls += "destroy"; destroyed = true }
        override fun isDestroyed(): Boolean = destroyed
    }

    @Test fun controllerRecoveryAndRelease() {
        val host = FakeHost()
        var now = 0L
        val controller = DuskWebViewController(host, DuskWebViewPolicy(timeoutSeconds = 10), { now }, maxRecoveries = 1)
        assertTrue(controller.shouldInterceptNavigation("file:///etc/passwd"))
        assertEquals(Recovery.IGNORE, controller.onTimeout())
        controller.onPageStarted("https://example.com")
        assertEquals(Recovery.IGNORE, controller.onTimeout())
        now = 10_001L
        assertEquals(Recovery.RELOAD, controller.onTimeout())
        assertEquals(Recovery.IGNORE, controller.onTimeout())
        assertEquals(listOf("reload"), host.calls)
        controller.onPageFinished()
        controller.onPageStarted("file:///bad")
        assertEquals(listOf("reload", "load:about:blank"), host.calls)
        assertEquals(Recovery.RECREATE, controller.onRenderProcessGone())
        assertEquals(1, controller.recoveryCount)
        assertEquals(Recovery.GIVE_UP, controller.onRenderProcessGone())
        assertEquals(DuskSslDecision.CANCEL, controller.onSslError("https://example.com", 1))
        controller.release()
        controller.release()
        assertTrue(controller.isReleased)
        assertEquals(listOf("reload", "load:about:blank", "recreate", "detach", "remove", "destroy"), host.calls)
        assertEquals(Recovery.IGNORE, controller.onTimeout())
        assertEquals(Recovery.GIVE_UP, controller.onRenderProcessGone())
    }

    @Test fun hooksAndOpenerErrors() {
        val hook = DuskWebViewHooks(
            chooser = { req -> if (req.allowMultiple) Outcome.Unsupported("custom", "multi") else Outcome.Failure(DuskFailure("拒绝", "choose_denied")) },
            downloader = { },
            dark = { },
        )
        assertIs<Outcome.Unsupported>(hook.chooseFile(FileRequest(listOf("image/*"), true)))
        assertIs<Outcome.Failure>(hook.chooseFile(FileRequest(listOf("image/*"), false)))
        assertIs<Outcome.Unsupported>(DuskWebViewHooks().chooseFile(FileRequest()))
        var delegated = 0
        val fake = WebOpener { delegated++; Outcome.Value(Unit) }
        val policy = DuskWebViewPolicy(allowedSchemes = setOf("https"))
        assertIs<Outcome.Failure>(DuskCustomTabs(policy = policy, opener = fake).open("http://example.com"))
        val disabled = DuskCustomTabs(policy = policy, disabled = true, opener = fake).open("https://example.com")
        assertEquals("external_browser_disabled", (disabled as Outcome.Failure).failure.code)
        assertEquals(Outcome.Value(Unit), DuskCustomTabs(policy = policy, opener = fake).open("https://example.com"))
        assertEquals(1, delegated)
        val failing = DuskCustomTabs(policy = policy, opener = WebOpener { Outcome.Failure(DuskFailure("阻止", "popup_blocked")) })
        assertEquals("popup_blocked", (failing.open("https://example.com") as Outcome.Failure).failure.code)
    }

    @Test fun pluginFreezesPolicyWithoutKernel() = runTest {
        DuskWebViewRuntime.reset()
        val host = DuskHost(ProcessRole.MAIN)
        try {
            val runtime = host.initialize(plan = PluginPlan().apply {
                install(WebViewPlugin, WebViewConfig(timeoutSeconds = 5, dataDirectorySuffix = "m7"))
            })
            assertNotNull(runtime.service(WebViewPlugin.key))
            assertTrue(DuskWebViewRuntime.isInstalled())
            assertEquals(5L, DuskWebViewRuntime.policy().timeoutSeconds)
            assertEquals("m7", DuskWebViewRuntime.policy().dataDirectorySuffix)
            assertEquals(0, DuskWebViewRuntime.kernelInitializations)
            assertFalse(DuskWebViewRuntime.ensureDataDirectorySuffix() && DuskWebViewRuntime.kernelInitializations > 0)
            val invalid = DuskHost(ProcessRole.MAIN)
            assertFailsWith<IllegalArgumentException> {
                invalid.initialize(plan = PluginPlan().apply {
                    install(WebViewPlugin, WebViewConfig(allowedSchemes = setOf("file")))
                })
            }
        } finally { host.close(); DuskWebViewRuntime.reset() }
    }
}
