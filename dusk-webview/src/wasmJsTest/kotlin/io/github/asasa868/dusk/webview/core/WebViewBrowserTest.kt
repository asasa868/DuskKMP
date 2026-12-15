/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 核对网页平台嵌入、策略阻止与外部打开限制。
 */
package io.github.asasa868.dusk.webview.core

import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.webview.tabs.DuskCustomTabs
import kotlin.test.*

class WebViewBrowserTest {
    @Test fun policyAndOpener() {
        val policy = DuskWebViewPolicy(timeoutSeconds = 2)
        assertFalse(policy.isUrlAllowed("file:///etc/passwd"))
        assertFalse(policy.allowsEmbedded("https://example.com", "http://example.com"))
        assertTrue(DuskWebViews.embedding().available)
        val disabled = DuskCustomTabs(policy = policy, disabled = true).open("https://example.com")
        assertEquals("external_browser_disabled", (disabled as Outcome.Failure).failure.code)
        val blocked = DuskCustomTabs(policy = policy).open("file:///etc/passwd")
        assertEquals("url_blocked", (blocked as Outcome.Failure).failure.code)
        val noGesture = DuskCustomTabs(policy = policy).open("https://example.com")
        if (noGesture is Outcome.Failure) {
            assertTrue(noGesture.failure.code in setOf("external_requires_gesture", "popup_blocked", "external_open_failed"))
        }
        var blockedEvents = 0
        val handle = DuskWebViews.create(policy = policy, callbacks = WebViewCallbacks(onBlocked = { blockedEvents++ }))
        handle.loadUrl("https://example.com")
        assertTrue(handle.currentUrl == "https://example.com")
        handle.loadUrl("file:///bad")
        assertEquals(1, blockedEvents)
        handle.release()
        assertTrue(handle.isDestroyed)
    }
}
