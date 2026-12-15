/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:29"
 * @version 0.1.0-alpha01
 * @description 验证注册、冻结、未附着和过期解绑。
 */
package io.github.asasa868.dusk.navigation.deeplink

import io.github.asasa868.dusk.navigation.DuskNavigation
import io.github.asasa868.dusk.navigation.config.DuskNavigationConfig
import io.github.asasa868.dusk.navigation.guard.DuskNavEvent
import io.github.asasa868.dusk.navigation.route.DuskRoute.Page
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class DispatchTest {
    @Test fun detachedAndUnsafe() = runTest {
        val links = mutableListOf(DuskDeepLink("dusk://read/{id}") { Page(it.getValue("id")) })
        val config = DuskNavigationConfig(links = links, pages = setOf("book"))
        val service = DuskNavigation(this, config)
        links.clear()
        val uri = "dusk://read/book"
        assertFalse(config.routers.dispatch(uri))
        assertEquals(DuskNavEvent.NOT_ATTACHED, service.events.replayCache.single())
        val controller = service.controller()
        val old = service.attach(controller)
        val current = service.attach(controller)
        old.close()
        for (bad in listOf("javascript:bad", "file://read/book", "dusk://read/..", uri + "/", uri + "%2f")) {
            assertFalse(config.routers.dispatch(bad))
        }
        assertTrue(config.routers.dispatch(uri))
        assertEquals(Page("book"), controller.stack.value.last().route)
        current.close()
        assertFalse(config.routers.dispatch(uri))
        service.close()
        assertEquals(0, config.routers.size())
    }
}
