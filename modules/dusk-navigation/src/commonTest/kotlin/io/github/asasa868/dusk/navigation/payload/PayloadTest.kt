/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:32"
 * @version 0.1.0-alpha01
 * @description 验证严格解码与主机许可交集。
 */
package io.github.asasa868.dusk.navigation.payload

import io.github.asasa868.dusk.core.MemoryKeyValueStore
import io.github.asasa868.dusk.navigation.*
import io.github.asasa868.dusk.navigation.config.*
import io.github.asasa868.dusk.navigation.route.DuskRoute.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class PayloadTest {
    @Test fun explicitParams() {
        val pages = DuskRouteRegistry()
        pages.register("read") { require(it?.get("id")?.jsonPrimitive?.intOrNull == 1); Page("read", it) }
        assertIs<RouteResolution.Success>(pages.decode("""{"page":"read","params":{"id":1}}"""))
        for (bad in listOf("{", """{"page":"read","params":1}""", """{"page":"read"}""")) {
            assertEquals(RouteResolution.InvalidParams, pages.decode(bad))
        }
        pages.unregister("read")
        assertEquals(RouteResolution.UnknownPage, pages.resolve(RoutePayload("read")))
    }
    @Test fun intersectHosts() = runTest {
        for (policy in listOf("home", "ignore", "https://ok.test", "https://other.test")) {
            val rules = RouteConfig(1, listOf(RouteRule("home", h5Hosts = listOf("ok.test", "other.test"))), policy)
            val resolver = DuskRouteConfigResolver(rules, { null }, MemoryKeyValueStore(), 1)
            val service = DuskNavigation(this, DuskNavigationConfig(resolver = resolver, h5Hosts = setOf("ok.test")))
            val nav = service.controller()
            service.attach(nav)
            val result = service.navigateByPayload("""{"page":"missing"}""")
            when (policy) {
                "home" -> assertEquals(Home, assertIs<RouteResolution.Success>(result).route)
                "https://ok.test" -> assertIs<Web>(nav.stack.value.last().route)
                else -> assertEquals(RouteResolution.Ignored(RouteResolution.UnknownPage), result)
            }
            service.close()
        }
    }
}
