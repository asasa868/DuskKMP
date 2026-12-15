/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:10"
 * @version 0.1.0-alpha01
 * @description 测试基座、四个替身与事件记录器的三端公共契约断言。
 */
package io.github.asasa868.dusk.testing

import io.github.asasa868.dusk.core.DuskContext
import io.github.asasa868.dusk.core.DuskPhase
import io.github.asasa868.dusk.core.DuskPlugin
import io.github.asasa868.dusk.core.DuskService
import io.github.asasa868.dusk.core.ResourceBinding
import io.github.asasa868.dusk.core.ServiceKey
import io.github.asasa868.dusk.core.di.BindingKey
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.InitStage
import io.github.asasa868.dusk.core.plugin.ProcessPolicy
import io.github.asasa868.dusk.core.system.NetworkType
import io.github.asasa868.dusk.core.system.Permission
import io.github.asasa868.dusk.core.system.PermissionStatus
import io.github.asasa868.dusk.testing.fakes.FakeDuskClock
import io.github.asasa868.dusk.testing.fakes.FakeKeyValueStore
import io.github.asasa868.dusk.testing.fakes.FakeNetworkMonitor
import io.github.asasa868.dusk.testing.fakes.FakePermissionRequester
import io.github.asasa868.dusk.testing.harness.DuskEventRecorder
import io.github.asasa868.dusk.testing.harness.DuskTestHarness
import io.github.asasa868.dusk.webview.core.DuskWebViewRuntime
import io.github.asasa868.dusk.webview.core.WebViewConfig
import io.github.asasa868.dusk.webview.core.WebViewPlugin
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.*

class CounterService(val id: String) : DuskService() {
    var closed: Int = 0
    var value: Int = 0
    override suspend fun close() { closed++ }
}

object CounterPlugin : DuskPlugin<String, CounterService> {
    override val key: ServiceKey<CounterService> = ServiceKey("test.counter")
    override fun freeze(configuration: String): String = configuration
    override suspend fun create(context: DuskContext, configuration: String): ResourceBinding<CounterService> =
        ResourceBinding(CounterService(configuration))
}

private fun plan(id: String): PluginPlan = PluginPlan().apply { install(CounterPlugin, id) }

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TestingContractTest {
    @Test fun harnessResetAndCloseNoResidual() = runTest {
        val harness = DuskTestHarness.create(plan("first"))
        val runtime = harness.runtime
        val service = runtime.service(CounterPlugin.key)
        assertEquals("first", service.id)
        assertEquals(DuskPhase.READY, runtime.snapshot().phase)

        val looping = harness.scope.launch { while (true) delay(10) }
        harness.clock.advanceBy(500)
        harness.keyValueStore.put("k", "v")
        harness.di.put(BindingKey<String>("demo"), "bound")
        assertEquals("v", harness.keyValueStore.get("k"))

        harness.reset()
        assertNotSame(runtime, harness.runtime)
        assertEquals(0L, harness.clock.millis.value)
        assertNull(harness.keyValueStore.get("k"))
        assertTrue(harness.di.snapshot().isEmpty())
        assertEquals(DuskPhase.CLOSED, runtime.snapshot().phase)
        assertTrue(service.closed >= 1)
        assertTrue(runtime.scope.coroutineContext[kotlinx.coroutines.Job]?.children?.none { it.isActive } != false)
        assertTrue(looping.isCancelled)

        val fresh = harness.runtime.service(CounterPlugin.key)
        assertNotSame(service, fresh)
        val lastRuntime = harness.runtime
        harness.close()
        harness.close()
        assertEquals(DuskPhase.CLOSED, lastRuntime.snapshot().phase)
        assertFails { harness.runtime }
        assertTrue(harness.scope.coroutineContext[Job]!!.isCompleted)
        assertFailsWith<IllegalStateException> { harness.reset() }
    }

    @Test fun parallelWebPoliciesStayWithTheirHosts() = runTest {
        suspend fun create(seconds: Long) = DuskTestHarness.create(PluginPlan().apply {
            install(WebViewPlugin, WebViewConfig(timeoutSeconds = seconds))
        })
        val a = async { create(10) }
        val b = async { create(30) }
        val first = a.await()
        val second = b.await()
        try {
            assertEquals(10L, first.runtime.service(WebViewPlugin.key).hostPolicy.timeoutSeconds)
            first.reset()
            assertEquals(30L, second.runtime.service(WebViewPlugin.key).hostPolicy.timeoutSeconds)
            assertFalse(DuskWebViewRuntime.isInstalled())
        } finally {
            first.close()
            second.close()
        }
    }

    @Test fun dualHarnessesAreIsolatedAndCloseReliably() = runTest {
        val one = DuskTestHarness.create(plan("one"))
        val two = DuskTestHarness.create(plan("two"))
        try {
            one.keyValueStore.put("shared", "one")
            two.keyValueStore.put("shared", "two")
            assertEquals("one", one.keyValueStore.get("shared"))
            assertEquals("two", two.keyValueStore.get("shared"))
            assertNotSame(one.runtime.service(CounterPlugin.key), two.runtime.service(CounterPlugin.key))
            assertEquals("one", one.runtime.service(CounterPlugin.key).id)
            assertEquals("two", two.runtime.service(CounterPlugin.key).id)
            one.di.put(BindingKey<String>("key"), "one")
            assertTrue(two.di.snapshot().isEmpty())
            DuskWebViewRuntime.recordKernelInitialization()
            val runtimeOne = one.runtime
            one.close()
            assertEquals(DuskPhase.CLOSED, runtimeOne.snapshot().phase)
            assertEquals("two", two.runtime.service(CounterPlugin.key).id)
            assertEquals(1, DuskWebViewRuntime.kernelInitializations)
            assertEquals("two", two.keyValueStore.get("shared"))
        } finally {
            one.close()
            two.close()
        }
        assertEquals(0, DuskWebViewRuntime.kernelInitializations)
        assertFalse(DuskWebViewRuntime.isInstalled())
    }

    @Test fun fakeClockPermissionNetworkAndStore() = runTest {
        val clock = FakeDuskClock(1000)
        clock.advanceBy(250)
        assertEquals(1250L, clock.now().toEpochMilliseconds())
        assertEquals(1250L, clock.millis.value)
        assertFails { clock.advanceBy(-1) }
        assertFailsWith<IllegalArgumentException> { clock.advanceBy(Long.MAX_VALUE) }
        assertEquals(1250L, clock.millis.value)
        clock.set(42)
        assertEquals(42L, clock.millis.value)
        clock.reset()
        assertEquals(0L, clock.millis.value)

        val monitor = FakeNetworkMonitor()
        assertNull(monitor.isConnected.value)
        monitor.start()
        monitor.start()
        assertEquals(true, monitor.isConnected.value)
        assertEquals(NetworkType.WIFI, monitor.type.value)
        monitor.setConnected(false)
        assertEquals(false, monitor.isConnected.value)
        assertEquals(NetworkType.NONE, monitor.type.value)
        assertEquals(false, withTimeout(1000) { monitor.isConnected.first { it == false } })
        monitor.setConnected(true)
        assertEquals(NetworkType.WIFI, monitor.type.value)
        monitor.setConnected(false)
        monitor.setType(NetworkType.CELLULAR)
        assertEquals(true, monitor.isConnected.value)
        assertEquals(NetworkType.CELLULAR, monitor.type.value)
        monitor.stop()
        assertNull(monitor.isConnected.value)
        assertEquals(NetworkType.UNKNOWN, monitor.type.value)

        val requester = FakePermissionRequester()
        val job = async { requester.requestAwait(listOf(Permission.CAMERA, Permission.MICROPHONE)) }
        withTimeout(1000) { while (requester.pendingCount < 1) delay(1) }
        assertEquals(1, requester.pendingCount)
        requester.completePending()
        withTimeout(1000) { while (requester.pendingCount < 1 || requester.requested.value.size < 2) delay(1) }
        requester.completePending(PermissionStatus.DENIED)
        job.join()
        assertEquals(mapOf(Permission.CAMERA to PermissionStatus.GRANTED, Permission.MICROPHONE to PermissionStatus.DENIED), job.await())
        assertEquals(listOf(Permission.CAMERA, Permission.MICROPHONE), requester.requested.value)
        assertEquals(0, requester.pendingCount)

        val cancelled = launch { requester.requestAwait(listOf(Permission.NOTIFICATIONS)) }
        withTimeout(1000) { while (requester.pendingCount < 1) delay(1) }
        cancelled.cancelAndJoin()
        assertEquals(0, requester.pendingCount)

        val waiting = async(start = CoroutineStart.UNDISPATCHED) {
            requester.requestAwait(listOf(Permission.CAMERA))
        }
        assertEquals(1, requester.pendingCount)
        requester.reset()
        waiting.join()
        assertTrue(waiting.isCancelled)
        assertTrue(requester.requested.value.isEmpty())
        assertEquals(0, requester.pendingCount)

        val store = FakeKeyValueStore()
        val values = mutableListOf<String?>()
        val observer = launch(UnconfinedTestDispatcher(testScheduler)) { store.observe("key").take(4).toList(values) }
        store.put("key", "a")
        store.put("key", "a")
        store.put("key", "b")
        store.remove("key")
        observer.join()
        assertEquals(listOf(null, "a", "b", null), values)
        store.writeAll(mapOf("x" to "1", "y" to "2"))
        assertEquals("1", store.get("x"))
        store.clear()
        assertNull(store.get("x"))
        val watching = async(start = CoroutineStart.UNDISPATCHED) { store.observe("x").toList() }
        store.close()
        assertEquals(listOf<String?>(null), watching.await())
        assertFailsWith<io.github.asasa868.dusk.core.DuskLifecycleException> { store.put("x", "late") }
        assertFailsWith<io.github.asasa868.dusk.core.DuskLifecycleException> { store.get("x") }
    }

    @Test fun eventRecorderVirtualTimeOrderAndTimeout() = runTest {
        val recorder = DuskEventRecorder<String>()
        recorder.record("start")
        recorder.assertSequence(listOf("start"))
        assertEquals(listOf("start"), recorder.snapshot())

        val producer = launch {
            delay(40)
            recorder.record("one")
            delay(60)
            recorder.record("two")
        }
        val start = testScheduler.currentTime
        val received = recorder.awaitCount(3, timeoutMillis = 500)
        assertEquals(listOf("start", "one", "two"), received)
        assertEquals(100L, testScheduler.currentTime - start)
        producer.join()
        recorder.assertSequence(listOf("start", "one", "two"))
        assertFailsWith<AssertionError> { recorder.assertSequence(listOf("start")) }
        recorder.clear()
        assertTrue(recorder.snapshot().isEmpty())

        val failStart = testScheduler.currentTime
        val timeout = assertFailsWith<kotlinx.coroutines.TimeoutCancellationException> {
            recorder.awaitCount(1, timeoutMillis = 75)
        }
        assertTrue(timeout is kotlinx.coroutines.TimeoutCancellationException)
        assertEquals(75L, testScheduler.currentTime - failStart)
        assertEquals(emptyList(), recorder.awaitCount(0, timeoutMillis = 10))
        assertFailsWith<IllegalArgumentException> { recorder.awaitCount(-1) }
        assertFailsWith<IllegalArgumentException> { recorder.awaitCount(1, 0) }
        val waiter = launch(start = CoroutineStart.UNDISPATCHED) { recorder.awaitCount(1) }
        waiter.cancelAndJoin()
        recorder.record("later")
        assertTrue(waiter.isCancelled)
        recorder.assertSequence(listOf("later"))
    }

    @Test fun harnessRejectsLeakedActiveRuntimeTaskAtClose() = runTest {
        val leaky = object : DuskPlugin<Unit, CounterService> {
            override val key: ServiceKey<CounterService> = ServiceKey("test.leak")
            override fun freeze(configuration: Unit) {}
            override suspend fun create(context: DuskContext, configuration: Unit): ResourceBinding<CounterService> {
                context.scope.launch { while (true) delay(1000) }
                return ResourceBinding(CounterService("leak"))
            }
        }
        val harness = DuskTestHarness.create(PluginPlan().apply { install(leaky, Unit) })
        val runtime = harness.runtime
        harness.close()
        assertEquals(DuskPhase.CLOSED, runtime.snapshot().phase)
        assertEquals(0, runtime.scope.coroutineContext[kotlinx.coroutines.Job]?.children?.count { it.isActive } ?: 0)
        assertFailsWith<io.github.asasa868.dusk.core.DuskLifecycleException> { runtime.service(leaky.key) }
        assertTrue(runtime.scope.coroutineContext[Job]!!.isCompleted)
    }

    @Test fun resetDetachesOldReferencesAndClosesObservers() = runTest {
        val harness = DuskTestHarness.create(plan("reset"))
        try {
            val previous = harness.scope.coroutineContext[Job]!!
            val store = harness.keyValueStore
            val observer = async(start = CoroutineStart.UNDISPATCHED) { store.observe("item").toList() }
            val permissions = harness.permissions
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                permissions.requestAwait(listOf(Permission.CAMERA))
            }
            val queued = async(start = CoroutineStart.UNDISPATCHED) {
                permissions.requestAwait(listOf(Permission.MICROPHONE))
            }
            val overlay = harness.overlay
            val clock = harness.clock
            val di = harness.di
            val scheduler = harness.scheduler
            val mark = harness.environment.timeSource.markNow()
            scheduler.advanceTimeBy(250)
            assertEquals(250L, mark.elapsedNow().inWholeMilliseconds)
            harness.reset()
            assertTrue(previous.isCompleted)
            pending.join()
            assertTrue(pending.isCancelled)
            queued.join()
            assertTrue(queued.isCancelled)
            assertEquals(listOf<String?>(null), observer.await())
            assertNull(store.snapshot.value)
            assertNotSame(permissions, harness.permissions)
            assertNotSame(overlay, harness.overlay)
            assertNotSame(scheduler, harness.scheduler)
            assertEquals(0L, harness.scheduler.currentTime)
            clock.advanceBy(123)
            di.put(BindingKey<String>("late"), "old")
            assertEquals(0L, harness.clock.millis.value)
            assertTrue(harness.di.snapshot().isEmpty())
        } finally {
            harness.close()
        }
    }

    @Test fun forkCopiesFrozenConfigurationAndRejectsInvalidPlan() = runTest {
        val plugin = object : DuskPlugin<MutableList<String>, CounterService> {
            override val key = ServiceKey<CounterService>("test.config")
            override fun freeze(configuration: MutableList<String>) = configuration.toMutableList()
            override suspend fun create(context: DuskContext, configuration: MutableList<String>) =
                ResourceBinding(CounterService(configuration.removeAt(0)))
        }
        val input = mutableListOf("original")
        val source = PluginPlan().apply {
            preset(plugin, input)
            stage(plugin.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        }
        input.clear()
        val harness = DuskTestHarness.create(source)
        try {
            source.disable(plugin.key)
            repeat(2) {
                val entry = harness.host.initializationSnapshot().entries.single()
                assertEquals(InitStage.DEFERRED, entry.stage)
                assertEquals(ProcessPolicy.MAIN_ONLY, entry.process)
                assertTrue(harness.host.activateDeferred().success)
                assertEquals("original", harness.runtime.service(plugin.key).id)
                harness.reset()
            }
        } finally {
            harness.close()
        }
        val invalid = plan("first")
        assertFailsWith<IllegalArgumentException> { invalid.install(CounterPlugin, "duplicate") }
        assertFailsWith<IllegalStateException> { invalid.fork() }
    }

    @Test fun closeReportsLeakAndStillCleansOtherResources() = runTest {
        val harness = DuskTestHarness.create(plan("leak"))
        val blocker = kotlinx.coroutines.CompletableDeferred<Unit>()
        val task = harness.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { blocker.await() }
            }
        }
        try {
            assertFailsWith<AssertionError> { harness.close() }
            assertFalse(task.isCompleted)
            assertNull(harness.keyValueStore.snapshot.value)
            assertFails { harness.runtime }
        } finally {
            blocker.complete(Unit)
            task.join()
            harness.close()
        }
        assertTrue(harness.scope.coroutineContext[Job]!!.isCompleted)
    }

    @Test fun concurrentClosuresWaitForTheSameRuntime() = runTest {
        val harness = DuskTestHarness.create(plan("parallel"))
        val service = harness.runtime.service(CounterPlugin.key)
        val job = harness.scope.coroutineContext[Job]!!
        val callers = List(8) {
            async {
                harness.close()
                assertTrue(job.isCompleted)
            }
        }
        callers.forEach { it.await() }
        assertEquals(1, service.closed)
    }

    @Test fun failedPluginCloseDoesNotSkipCleanup() = runTest {
        val plugin = object : DuskPlugin<Unit, DuskService> {
            override val key = ServiceKey<DuskService>("test.failed-close")
            override fun freeze(configuration: Unit) = Unit
            override suspend fun create(context: DuskContext, configuration: Unit): ResourceBinding<DuskService> =
                ResourceBinding(object : DuskService() {
                    override suspend fun close() { error("插件关闭失败") }
                })
        }
        val harness = DuskTestHarness.create(PluginPlan().apply { install(plugin, Unit) })
        val task = harness.scope.launch { awaitCancellation() }
        harness.di.put(BindingKey<String>("value"), "demo")
        assertFailsWith<io.github.asasa868.dusk.core.DuskCloseException> { harness.close() }
        assertTrue(task.isCompleted)
        assertTrue(harness.di.snapshot().isEmpty())
        assertNull(harness.keyValueStore.snapshot.value)
        harness.close()
    }
}
