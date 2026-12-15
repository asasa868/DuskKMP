package io.github.asasa868.dusk.core

import io.github.asasa868.dusk.core.di.*
import io.github.asasa868.dusk.core.system.*
import io.github.asasa868.dusk.core.util.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*
import kotlin.time.*

class HostContractTest {
    @Test fun isolatesScopesTagsAndFactories() {
        val di = DuskDI()
        val first = BindingKey<Any>("reader", "session")
        val second = BindingKey<Any>("reader", "session", "copy")
        val root = BindingKey<String>("name")
        var calls = 0
        di.put(root, "test")
        di.lazyPut(first) { calls++; Any() }
        di.factory(second) { Any() }
        assertEquals(3, di.snapshot().size)
        assertEquals(0, calls)
        assertSame(di.find(first), di.find(first))
        assertEquals(1, calls)
        assertNotSame(di.find(second), di.find(second))
        assertFails { di.put(BindingKey<String>("reader", "session"), "collision") }
        di.clearScope("session")
        assertNull(di.findOrNull(first))
        assertEquals("test", di.find(root))
        assertTrue(di.remove(root))
        assertFalse(di.remove(root))
    }

    @Test fun usesInjectedTimeAndDispatcher() = runTest {
        val clock = object : Clock { override fun now() = Instant.fromEpochMilliseconds(1234) }
        val time = TestTimeSource()
        val worker = StandardTestDispatcher(testScheduler)
        val env = DuskEnvironment(clock, time, DuskDispatchers(worker))
        val mark = env.timeSource.markNow()
        time += Duration.parse("1s")
        assertEquals(1000L, mark.elapsedNow().inWholeMilliseconds)
        assertEquals(1234L, env.nowMillis())
        assertSame(worker, env.dispatchers.worker)
        assertTrue(DuskVersion.current().matches(Regex("[0-9]+[.][0-9]+[.][0-9]+.*")))
    }

    @Test fun routesOnlyWhileRegisteredAndSerializesDenials() = runTest {
        val routes = UriRouters()
        val registration = routes.register { true }
        assertFalse(routes.dispatch("javascript:alert(1)"))
        assertTrue(routes.dispatch("dusk://reader"))
        registration.close()
        assertFalse(routes.dispatch("dusk://reader"))
        var busy = false
        val requester = object : PermissionRequester() {
            override suspend fun request(key: Permission): PermissionStatus {
                check(!busy)
                busy = true
                yield()
                busy = false
                return PermissionStatus.DENIED
            }
        }
        val replies = List(4) { async { requester.requestAwait(listOf(Permission.CAMERA)) } }.awaitAll()
        assertTrue(replies.all { it[Permission.CAMERA] == PermissionStatus.DENIED })
        assertIs<Outcome.Unsupported>(requester.openSettings())
    }
}
