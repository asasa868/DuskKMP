/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 核对平台行为、边界和拒绝原因。
 */
package io.github.asasa868.dusk.notification.channel

import io.github.asasa868.dusk.core.*
import kotlin.test.*

class NotificationDesktopTest {
    @Test fun noSystemChannels() {
        val channels = notificationChannels()
        assertNull(channels.find("download"))
        assertTrue(channels.ensureDefaults().values.all { it is Outcome.Unsupported && it.capability == "notification.channel" })
        assertIs<Outcome.Unsupported>(channels.deleteGroup("dusk"))
    }
}
