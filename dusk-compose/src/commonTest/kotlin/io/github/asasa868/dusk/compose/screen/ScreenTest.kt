/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:26"
 * @version 0.1.0-alpha01
 * @description 页面曝光按页面键去重，切换后使用新回调。
 */
package io.github.asasa868.dusk.compose.screen

import kotlin.test.*

class ScreenTest {
    @Test fun deduplicatePage() {
        val pages = PageExposure()
        val seen = mutableListOf<String>()
        pages.visit("a", seen::add)
        pages.visit("a") { fail() }
        pages.visit("b") { seen.add("new-" + it) }
        assertEquals(listOf("a", "new-b"), seen)
        assertFailsWith<IllegalArgumentException> { pages.visit("", seen::add) }
    }
}
