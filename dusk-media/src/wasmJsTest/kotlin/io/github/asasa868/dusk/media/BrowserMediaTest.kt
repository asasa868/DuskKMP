/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 实际创建网页视频元素并验证不能附带请求头的地址。
 */
package io.github.asasa868.dusk.media

import io.github.asasa868.dusk.media.player.*
import io.github.asasa868.dusk.media.config.*
import io.github.asasa868.dusk.media.audio.*
import kotlin.test.*
class BrowserMediaTest {
    @Test fun rejectedHeaders() {
        val engine = BrowserPlayer(DuskMediaConfig())
        engine.prepare(DuskMediaItem("blob:local",mapOf("X-Dusk" to "fixture")))
        assertEquals(DuskMediaError.HEADERS,engine.snapshot().error)
        engine.release()
        assertFalse(routeEvents)
    }
}
