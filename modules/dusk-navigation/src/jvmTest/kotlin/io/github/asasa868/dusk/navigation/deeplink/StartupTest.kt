/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:50"
 * @version 0.1.0-alpha01
 * @description 桌面启动只消费一个有效链接。
 */
package io.github.asasa868.dusk.navigation.deeplink

import io.github.asasa868.dusk.core.system.UriRouters
import kotlin.test.*

class StartupTest {
    @Test fun firstArgument() {
        val routers = UriRouters()
        val seen = mutableListOf<String>()
        routers.register { seen += it; true }
        assertTrue(routers.handleArguments(arrayOf("--help", "file://x", "dusk://home", "dusk://other")))
        assertEquals(listOf("dusk://home"), seen)
    }
}
