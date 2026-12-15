/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 核对桌面嵌入限制与外开阻止的明确返回。
 */
package io.github.asasa868.dusk.webview.core

import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.webview.tabs.DuskCustomTabs
import kotlin.test.*

class WebViewDesktopTest {
    @Test fun embeddingUnavailableAndOpenerBlocked() {
        val availability = DuskWebViews.embedding()
        assertFalse(availability.available)
        assertNotNull(availability.reason)
        assertTrue(availability.state == EmbeddingState.UNSUPPORTED || availability.state == EmbeddingState.DISABLED)

        val policy = DuskWebViewPolicy(allowedSchemes = setOf("https"))
        val disabled = DuskCustomTabs(policy = policy, disabled = true).open("https://example.com")
        assertEquals("external_browser_disabled", (disabled as Outcome.Failure).failure.code)
        val blocked = DuskCustomTabs(policy = policy).open("http://example.com")
        assertEquals("url_blocked", (blocked as Outcome.Failure).failure.code)

        var embeddingEvents = 0
        var errorEvents = 0
        var blockedEvents = 0
        val handle = DuskWebViews.create(
            host = null,
            policy = policy,
            callbacks = WebViewCallbacks(
                onEmbeddingUnavailable = { embeddingEvents++ },
                onError = { errorEvents++ },
                onBlocked = { blockedEvents++ },
            ),
        )
        handle.loadUrl("https://example.com")
        handle.loadUrl("file:///etc/passwd")
        assertEquals(1, blockedEvents)
        assertEquals(1, errorEvents)
        assertTrue(embeddingEvents >= 1)
        assertNotNull(handle.currentUrl)
        handle.release()
        handle.release()
        assertTrue(handle.isDestroyed)
        assertNull(handle.native)
    }
}
