/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:50"
 * @version 0.1.0-alpha01
 * @description 网页只接收根相对站内路径。
 */
package io.github.asasa868.dusk.navigation.deeplink

import io.github.asasa868.dusk.core.system.UriRouters
import kotlin.test.*

class HistoryTest {
    @Test fun sameOriginOnly() {
        val routers = UriRouters()
        routers.register { it == "dusk://home" }
        assertFalse(routers.openPath("//other.test", false))
        assertFalse(routers.openPath("https://other.test", false))
        assertTrue(routers.openPath("/home", false))
    }
}
