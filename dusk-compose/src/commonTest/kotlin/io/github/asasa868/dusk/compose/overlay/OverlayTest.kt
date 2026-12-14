/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:26"
 * @version 0.1.0-alpha01
 * @description 验证降级、独占交接、操作结果与卸载。
 */
package io.github.asasa868.dusk.compose.overlay

import kotlin.test.*

class OverlayTest {
    @Test fun exclusiveAndFallback() {
        val sent = mutableListOf<String>()
        val feedback = Feedback(ToastTarget { text, _ -> sent.add(text) })
        val controller = OverlayController(feedback)
        controller.snackbar("降级")
        feedback.toastEnabled = false
        controller.snackbar("禁用")
        assertEquals(listOf("降级"), sent)
        val a = Any()
        val b = Any()
        assertTrue(controller.acquire(a))
        assertFalse(controller.acquire(b))
        val results = mutableListOf<Boolean>()
        controller.dialog(DialogRequest("确认", results::add))
        controller.resolve(true)
        controller.dialog(DialogRequest("取消", results::add))
        controller.showLoading(null)
        controller.release(b)
        assertEquals("", controller.loading)
        controller.release(a)
        assertNull(controller.loading)
        assertEquals(listOf(true, false), results)
        assertTrue(controller.acquire(b))
        controller.release(b)
    }
}
