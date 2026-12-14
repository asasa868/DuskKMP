/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:27"
 * @version 0.1.0-alpha01
 * @description 覆盖栈操作、重建和非法快照回退。
 */
package io.github.asasa868.dusk.navigation.controller

import io.github.asasa868.dusk.navigation.route.DuskRoute.*
import io.github.asasa868.dusk.navigation.h5.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class StackTest {
    @Test fun stackRoundTrip() = runTest {
        val nav = DuskNavController(this)
        assertFalse(nav.pop())
        nav.navigate(Page("one")).join()
        val id = nav.stack.value.last().id
        nav.navigateAndAwait(Page("one"))
        nav.replace(DuskH5Route("https://example.org", ExternalPolicy.BLOCK)).join()
        val restored = DuskNavController(this, saved = nav.save())
        assertEquals(nav.stack.value, restored.stack.value)
        assertFalse(restored.popTo("missing"))
        assertTrue(restored.popTo(id))
        assertTrue(restored.pop())
        restored.reset(Page("new"))
        assertEquals(Page("new"), restored.stack.value.single().route)
    }

    @Test fun invalidEntryDropsWholeSnapshot() = runTest {
        val nav = DuskNavController(this)
        nav.navigateAndAwait(Page("old"))
        for (bad in listOf("{", nav.save().replace("old", ""), nav.save().replace("page", "unknown"))) {
            assertEquals(Home, DuskNavController(this, saved = bad).stack.value.single().route)
        }
        assertEquals(Home, DuskNavController(this, saved = nav.save()) { it == Home }.stack.value.single().route)
        assertFailsWith<IllegalArgumentException> { Web("javascript:alert(1)", ExternalPolicy.BLOCK) }
    }
}
