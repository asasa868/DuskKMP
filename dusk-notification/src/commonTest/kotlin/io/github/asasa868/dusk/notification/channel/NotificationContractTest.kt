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

class NotificationContractTest {
    @Test fun preserveImportance() {
        val spec = ChannelSpec("a", "甲", 3)
        assertEquals(ChannelOutcome.CREATED, decision(spec, null))
        assertEquals(ChannelOutcome.EXISTING, decision(spec, ChannelSnapshot("a", 3, null)))
        assertEquals(ChannelOutcome.IMPORTANCE_DIFFERS, decision(spec, ChannelSnapshot("a", 0, null)))
        assertEquals(setOf("call", "message", "media", "download"), DuskNotificationChannels().ensureDefaults().keys)
    }
}
