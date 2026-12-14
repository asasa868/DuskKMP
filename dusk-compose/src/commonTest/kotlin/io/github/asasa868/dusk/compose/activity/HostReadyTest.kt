/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:26"
 * @version 0.1.0-alpha01
 * @description 宿主创建到首帧只触发一次。
 */
package io.github.asasa868.dusk.compose.activity

import kotlin.test.*

class HostReadyTest {
    @Test fun firstReadyOnly() {
        val gate = FirstFrame()
        assertFalse(gate.ready)
        var count = 0
        repeat(3) { gate.mark { count++ } }
        assertTrue(gate.ready)
        assertEquals(1, count)
    }
}
