package io.github.asasa868.dusk.state

import io.github.asasa868.dusk.state.page.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PageRecoveryTest {
    private var saved: PageSnapshot? = null
    private val store = object : PageSnapshotStore {
        override fun read(key: String) = saved
        override fun write(snapshot: PageSnapshot) { saved = snapshot }
        override fun remove(key: String) { saved = null }
    }
    private val recovery = PageRecovery("reader", object : StateCodec<Int> {
        override fun encode(state: Int) = state.toString()
        override fun decode(payload: String) = payload.toInt()
    }, store)

    @Test fun restoresStateWithoutReplayingEffects() = runTest {
        val page = PageController<Int, Int>(0, this, 1, recovery)
        page.updateState { it + 7 }
        assertTrue(page.saveState())
        assertTrue(page.tryEmitEffect(1))
        assertFalse(page.tryEmitEffect(2))
        page.close()
        val next = PageController<Int, Int>(0, this, 1, recovery)
        assertEquals(7, next.state.value)
        val readers = List(2) { async { next.effects.first() } }
        next.emitEffect(3)
        next.emitEffect(4)
        assertEquals(listOf(3, 4), readers.awaitAll().sorted())
        next.close()
        assertFalse(next.tryEmitEffect(1))
    }

    @Test fun discardsCorruptSnapshotAndReportsTaskError() = runTest {
        saved = PageSnapshot(1, "reader", "bad")
        var errors = 0
        val page = PageController<Int, Int>(9, this, recovery = recovery) { errors++ }
        assertNull(saved)
        assertEquals(9, page.state.value)
        page.launchTask { error("测试") }.join()
        assertEquals(2, errors)
        page.close()
    }

    @Test fun retriesSamePageStopsOnShortPageAndCloses() = runTest {
        val requests = mutableListOf<Int>()
        val pages = PageListController(this, 2) { page ->
            requests += page
            if (requests.size == 2) error("离线")
            if (page == 1) listOf(1, 2) else listOf(3)
        }
        val first = pages.refresh()!!
        assertNull(pages.loadMore())
        first.join()
        pages.loadMore()!!.join()
        assertEquals(1, pages.state.value.page)
        pages.retry()!!.join()
        assertEquals(listOf(1, 2, 2), requests)
        assertEquals(listOf(1, 2, 3), pages.state.value.items)
        assertNull(pages.loadMore())
        pages.close()
        assertNull(pages.refresh())
    }
}
