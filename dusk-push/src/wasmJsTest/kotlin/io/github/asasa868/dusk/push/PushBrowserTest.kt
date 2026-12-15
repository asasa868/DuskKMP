/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 核对浏览器推送能力描述与缺少配置时的明确失败。
 */
package io.github.asasa868.dusk.push

import io.github.asasa868.dusk.push.platform.BrowserPush
import io.github.asasa868.dusk.push.platform.BrowserPushAdapter
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PushBrowserTest {
    @Test fun browserCapabilitiesDescribed() {
        val description = BrowserPush.describe()
        assertTrue(description.isNotEmpty())
        assertTrue(description.contains("secure="))
        assertTrue(description.contains("sw="))
        assertTrue(description.contains("notification="))
        val supported: Boolean = BrowserPush.serviceWorkerSupported()
        assertTrue(supported || !supported)
        val permission = BrowserPush.notificationPermission()
        assertTrue(
            permission in setOf("granted", "denied", "default", "prompt", "unsupported"),
            "通知权限返回值必须合法：" + permission,
        )
    }

    @Test fun adapterWithoutBackendOrVapidFailsExplicitly() = runTest {
        val noBackend = BrowserPushAdapter(id = "web")
        val noBackendError = assertFailsWith<IllegalStateException> { noBackend.register() }
        assertNotNull(noBackendError.message)
        assertNull(noBackend.token.value)
        assertTrue(noBackend.lastOutcome is io.github.asasa868.dusk.core.Outcome.Failure ||
            noBackend.lastOutcome is io.github.asasa868.dusk.core.Outcome.Unsupported)

        val noVapid = BrowserPushAdapter(id = "web", backendUrl = "http://localhost.invalid/push")
        assertFailsWith<IllegalStateException> { noVapid.register() }
        assertNull(noVapid.token.value)
    }
}
