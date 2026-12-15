/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 检查平台错误码与路由事件支持。
 */
package io.github.asasa868.dusk.media

import io.github.asasa868.dusk.media.player.*
import io.github.asasa868.dusk.media.audio.routeEvents
import kotlin.test.*
class AndroidMediaTest {
    @Test fun errors() {
        assertEquals(DuskMediaError.NETWORK,mediaError(2001))
        assertEquals(DuskMediaError.DECODE,mediaError(4003))
        assertEquals(DuskMediaError.FORMAT,mediaError(3002))
        assertTrue(routeEvents)
    }
}
