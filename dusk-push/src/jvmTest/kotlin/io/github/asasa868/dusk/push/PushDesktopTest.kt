/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 核对桌面托盘通知可用性、不可用分支与常驻连接消息解析。
 */
package io.github.asasa868.dusk.push

import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.push.event.DuskPushMessage
import io.github.asasa868.dusk.push.platform.DesktopPushHost
import io.github.asasa868.dusk.push.platform.NotificationPermissionMode
import io.github.asasa868.dusk.push.platform.parseDesktopPushLine
import io.github.asasa868.dusk.push.platform.platformNotificationPermissionMode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

class PushDesktopTest {
    @Test fun trayMatchesPermissionMode() = runTest {
        val host = DesktopPushHost()
        val available = host.trayAvailable()
        val mode = platformNotificationPermissionMode()
        assertEquals(
            if (available) NotificationPermissionMode.NOT_REQUIRED else NotificationPermissionMode.UNAVAILABLE,
            mode,
        )
        val unavailable = DesktopPushHost(false)
        assertFalse(unavailable.trayAvailable())
        val result = unavailable.showNotification(DuskPushMessage("desktop", title = "标题")) {}
        assertIs<Outcome.Unsupported>(result)
        assertEquals("push.notification", result.capability)
        assertEquals("tray_unavailable", result.reason)
        if (!available) {
            val automatic = host.showNotification(DuskPushMessage("desktop", title = "标题")) {}
            assertIs<Outcome.Unsupported>(automatic)
            assertEquals("tray_unavailable", automatic.reason)
        }
    }

    @Test fun parsesDesktopLineJson() {
        val line = """{"title":"标题","body":"正文","data":{"k":"v"},"clickUri":"dusk://push/1"}"""
        val message = parseDesktopPushLine("desktop", line)
        assertEquals(
            DuskPushMessage(
                channelId = "desktop",
                title = "标题",
                body = "正文",
                data = mapOf("k" to "v"),
                clickUri = "dusk://push/1",
            ),
            message,
        )
        assertNull(parseDesktopPushLine("desktop", "不是 JSON"))
        assertNull(parseDesktopPushLine("desktop", "   "))
    }
}
