package io.github.asasa868.dusk.state

import io.github.asasa868.dusk.state.offline.*
import io.github.asasa868.dusk.state.retry.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class OfflineStrategyTest {
    private var value = OfflineValue(1, 0L)
    private val cache = object : OfflineCache<Int> {
        override suspend fun read() = value
        override suspend fun write(value: OfflineValue<Int>) { this@OfflineStrategyTest.value = value }
    }

    @Test fun expiresAtBoundaryAndSharesForcedRefresh() = runTest {
        var now = 299999L
        var calls = 0
        val resource = OfflineFirstResource(cache, nowMillis = { now }) { yield(); ++calls + 1 }
        resource.start(this).join()
        assertEquals(0, calls)
        now++
        resource.start(this).join()
        assertEquals(2, resource.state.value.data)
        val forced = resource.refresh(this)
        assertSame(forced, resource.refresh(this))
        forced.join()
        assertEquals(2, calls)
        assertEquals(now, value.updatedAtMillis)
    }

    @Test fun networkFallbackAndStaleRefreshKeepSourceAndError() = runTest {
        val resource = OfflineFirstResource(cache, OfflineStrategy.NETWORK_FIRST) { error("失败") }
        resource.start(this).join()
        assertEquals(OfflineOrigin.CACHE, resource.state.value.source)
        assertNotNull(resource.state.value.error)
        val gate = CompletableDeferred<Int>()
        val next = OfflineFirstResource(cache, OfflineStrategy.STALE_WHILE_REVALIDATE) { gate.await() }
        val job = next.start(this)
        yield()
        assertEquals(1, next.state.value.data)
        gate.complete(8)
        job.join()
        assertEquals(8, next.state.value.data)
        assertEquals(OfflineOrigin.NETWORK, next.state.value.source)
    }

    @Test fun capsJitterAndPropagatesCancellation() = runTest {
        val delays = mutableListOf<Long>()
        val policy = BackoffPolicy(4, 10, 30, jitter = 0.5, random = { 1.0 }, sleep = { delays += it })
        assertEquals(4, policy.execute { if (it < 4) error("失败") else it })
        assertEquals(listOf(15L, 30L, 30L), delays)
        assertFailsWith<CancellationException> { policy.execute<Unit> { throw CancellationException() } }
        assertEquals(3, delays.size)
        assertFails { BackoffPolicy(0) }
    }
}
