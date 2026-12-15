/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:28"
 * @version 0.1.0-alpha01
 * @description 验证守卫环、异常、取消及重建后并发读取。
 */
package io.github.asasa868.dusk.navigation.guard

import io.github.asasa868.dusk.navigation.controller.DuskNavController
import io.github.asasa868.dusk.navigation.route.DuskRoute.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.*

class GuardTest {
    @Test fun boundedRedirect() = runTest {
        val seen = mutableListOf<String>()
        val nav = DuskNavController(this, guards = listOf(
            DuskNavGuard { seen += it.key; Decision.Allow }, DuskNavGuard { Decision.Redirect(Home) }
        ), redirectLimit = 2)
        assertFalse(nav.navigateAndAwait(Page("a")))
        assertEquals(listOf("a", "home", "home"), seen)
        assertEquals(DuskNavEvent.REDIRECT_LIMIT, nav.events.replayCache.single())
        assertFalse(nav.pop())
    }
    @Test fun cancelAndError() = runTest {
        val nav = DuskNavController(this, guards = listOf(DuskNavGuard {
            if (it == Home) Decision.Cancel else error("阻止")
        }))
        assertFalse(nav.navigateAndAwait(Home))
        assertTrue(nav.events.replayCache.isEmpty())
        assertFalse(nav.replaceAndAwait(Page("a")))
        assertEquals(DuskNavEvent.GUARD_FAILED, nav.events.replayCache.single())
    }
    @Test fun onceAfterRestore() = runTest {
        val nav = DuskNavController(this)
        val id = nav.stack.value.single().id
        nav.navigateAndAwait(Home)
        val result = RouteResult(JsonPrimitive(7))
        nav.finish(id, result)
        val restored = DuskNavController(this, saved = nav.save())
        val readers = List(2) { async { withTimeoutOrNull(10) { restored.results(id) } } }
        assertEquals(listOf(result), readers.awaitAll().filterNotNull())
        val next = DuskNavController(this, saved = restored.save())
        assertNull(withTimeoutOrNull(10) { next.results(id) })
        next.reset(Home)
        assertFailsWith<CancellationException> { next.results(id) }
    }
}
