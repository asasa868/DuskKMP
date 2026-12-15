/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 核对 Android 通知权限模式阈值与通道基础校验。
 */
package io.github.asasa868.dusk.push

import io.github.asasa868.dusk.push.client.DuskPushClient
import io.github.asasa868.dusk.push.event.DuskPushMessage
import io.github.asasa868.dusk.push.platform.NotificationPermissionMode
import io.github.asasa868.dusk.push.platform.androidPermissionMode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AndroidPushTest {
    @Test fun androidPermissionThresholds() {
        assertEquals(NotificationPermissionMode.NOT_REQUIRED, androidPermissionMode(32, true))
        assertEquals(NotificationPermissionMode.DISABLED, androidPermissionMode(32, false))
        assertEquals(NotificationPermissionMode.REQUIRED, androidPermissionMode(33, true))
        assertEquals(NotificationPermissionMode.REQUIRED, androidPermissionMode(33, false))
    }

    @Test fun messageDefaultsAndIdValidation() = runTest {
        val message = DuskPushMessage(channelId = "vendor")
        assertEquals("vendor", message.channelId)
        assertNull(message.title)
        assertNull(message.body)
        assertEquals(emptyMap(), message.data)
        assertNull(message.clickUri)

        val client = DuskPushClient(scope = this)
        assertFailsWith<IllegalArgumentException> {
            client.enqueue("  ") { error("无效标识不应创建适配器") }
        }
    }
}
