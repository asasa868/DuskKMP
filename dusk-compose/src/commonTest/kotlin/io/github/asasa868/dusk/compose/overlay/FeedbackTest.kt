/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:26"
 * @version 0.1.0-alpha01
 * @description 验证无宿主与禁用分支。
 */
package io.github.asasa868.dusk.compose.overlay

import io.github.asasa868.dusk.core.Outcome
import kotlin.test.*

class FeedbackTest {
    @Test fun directSwitch() {
        var sent = 0
        val feedback = Feedback(ToastTarget { _, long -> sent++; long })
        assertIs<Outcome.Value<Unit>>(feedback.toast("提示", true))
        feedback.toastEnabled = false
        assertIs<Outcome.Unsupported>(feedback.toast("关闭"))
        assertEquals(1, sent)
        assertIs<Outcome.Unsupported>(Feedback().toast("无窗口"))
        assertFailsWith<IllegalArgumentException> { feedback.toast("") }
    }
}
