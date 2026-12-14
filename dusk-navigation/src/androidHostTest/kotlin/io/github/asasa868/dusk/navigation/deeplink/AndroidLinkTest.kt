/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:50"
 * @version 0.1.0-alpha01
 * @description 安卓宿主拒绝未知和危险协议。
 */
package io.github.asasa868.dusk.navigation.deeplink

import io.github.asasa868.dusk.core.system.UriRouters
import kotlin.test.*

class AndroidLinkTest {
    @Test fun rejectDangerousScheme() {
        val routers = UriRouters()
        routers.register { true }
        assertFalse(routers.dispatch("javascript://read"))
        assertFalse(routers.dispatch("dusk:///read"))
        assertTrue(routers.dispatch("dusk://read"))
    }
}
