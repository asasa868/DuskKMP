/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:38"
 * @version 0.1.0-alpha01
 * @description 拒绝空标题和空取消按钮。
 */
package io.github.asasa868.dusk.auth.biometric

import kotlin.test.*

class PromptTest {
    @Test fun validLabels() {
        assertEquals("取消", Prompt("验证").cancel)
        assertFailsWith<IllegalArgumentException> { Prompt(" ") }
        assertFailsWith<IllegalArgumentException> { Prompt("验证", "") }
    }
}
