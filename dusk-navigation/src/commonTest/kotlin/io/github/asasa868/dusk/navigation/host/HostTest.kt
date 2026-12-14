/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:13"
 * @version 0.1.0-alpha01
 * @description 验证宽度边界、同路由身份和返回不产生副栈。
 */
package io.github.asasa868.dusk.navigation.host

import io.github.asasa868.dusk.navigation.controller.DuskNavController
import io.github.asasa868.dusk.navigation.route.DuskRoute
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class HostTest {
    @Test fun resizeAndBack() = runTest {
        val nav = DuskNavController(this)
        assertFalse(nav.pop())
        nav.navigateAndAwait(DuskRoute.Home)
        val stack = nav.stack.value
        assertNotEquals(stack.first().id, stack.last().id)
        assertEquals(listOf(stack.last()), panes(stack, 839f))
        assertEquals(stack, panes(stack, 840f))
        assertTrue(nav.pop())
        assertEquals(listOf(stack.first()), panes(nav.stack.value, 920f))
    }
}
