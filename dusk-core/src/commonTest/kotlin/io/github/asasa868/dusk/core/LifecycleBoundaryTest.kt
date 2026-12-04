@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.asasa868.dusk.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 覆盖创建补偿、关闭等待与缓存服务的失效边界。 */
class LifecycleBoundaryTest {
    private class Service(private val onClose: suspend () -> Unit = {}) : DuskService() {
        fun read(): Int { ensureServiceActive(); return 7 }
        override suspend fun close() { onClose() }
    }

    private fun plugin(name: String, create: suspend (DuskContext) -> Service) = object : DuskPlugin<Unit, Service> {
        override val key = ServiceKey<Service>(name)
        override fun freeze(configuration: Unit) = Unit
        override suspend fun create(context: DuskContext, configuration: Unit) = ResourceBinding(create(context))
    }

    @Test
    fun cancelledCreatorCompletesSuspendingCompensationAndRemainsCancelled() = runTest {
        val entered = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        lateinit var lifecycle: DuskLifecycle
        lateinit var ownedJob: Job
        val first = plugin("first") {
            lifecycle = it.lifecycle
            ownedJob = it.scope.coroutineContext[Job]!!
            assertEquals(DuskPhase.CREATING, lifecycle.phase)
            Service { delay(10); events += "first" }
        }
        val second = plugin("second") { entered.complete(Unit); awaitCancellation() }
        val creator = async { Dusk.create { install(first, Unit); install(second, Unit) } }
        entered.await()

        creator.cancel()
        creator.join()

        assertTrue(creator.isCancelled)
        assertEquals(listOf("first"), events)
        assertEquals(DuskPhase.FAILED, lifecycle.phase)
        assertFalse(ownedJob.isActive)
    }

    @Test
    fun partialCreationCleansLocalResourceBeforeFrameworkRollbackAndAggregatesFailures() = runTest {
        val events = mutableListOf<String>()
        val first = plugin("first") { Service { events += "first"; error("补偿再次失败") } }
        val broken = plugin("broken") {
            val partial = Service { delay(1); events += "partial" }
            try { error("主创建失败") }
            catch (failure: Throwable) {
                withContext(NonCancellable) { partial.close() }
                throw failure
            }
        }

        val failure = assertFailsWith<DuskInitializationException> {
            Dusk.create { install(first, Unit); install(broken, Unit) }
        }

        assertEquals(listOf("partial", "first"), events)
        assertEquals("主创建失败", failure.cause?.message)
        assertEquals(listOf("first"), failure.rollbackFailedKeys)
        assertEquals("补偿再次失败", failure.suppressedExceptions.single().message)
    }

    @Test
    fun cancellingCloseLeaderDoesNotCancelSharedCloseAndCachedServiceFailsImmediately() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var closes = 0
        val plugin = plugin("service") { Service { closes++; started.complete(Unit); release.await() } }
        val runtime = Dusk.create(DuskEnvironment(dispatchers = DuskDispatchers(StandardTestDispatcher(testScheduler)))) {
            install(plugin, Unit)
        }
        val service = runtime.service(plugin.key)
        assertEquals(7, service.read())
        val leader = launch { runtime.close() }
        started.await()
        val follower = async { runtime.close() }
        runCurrent()

        leader.cancel()
        leader.join()

        assertTrue(leader.isCancelled)
        assertFalse(follower.isCompleted)
        assertEquals(DuskPhase.CLOSING, runtime.snapshot().phase)
        assertEquals(DuskPhase.CLOSING, assertFailsWith<DuskLifecycleException> { service.read() }.phase)
        assertFailsWith<DuskLifecycleException> { runtime.service(plugin.key) }
        release.complete(Unit)
        follower.await()
        runtime.close()
        assertEquals(1, closes)
        assertEquals(DuskPhase.CLOSED, runtime.snapshot().phase)
        assertEquals(DuskPhase.CLOSED, assertFailsWith<DuskLifecycleException> { service.read() }.phase)
    }

    @Test
    fun cancellingFollowerDoesNotInterruptLeaderAndReentrantCloseFailsWithoutWaiting() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var reentrantPhase: DuskPhase? = null
        lateinit var runtime: DuskRuntime
        val plugin = plugin("service") {
            Service {
                entered.complete(Unit)
                reentrantPhase = assertFailsWith<DuskLifecycleException> { runtime.close() }.phase
                release.await()
            }
        }
        runtime = Dusk.create(DuskEnvironment(dispatchers = DuskDispatchers(StandardTestDispatcher(testScheduler)))) {
            install(plugin, Unit)
        }
        val leader = async { runtime.close() }
        entered.await()
        val follower = launch { runtime.close() }
        runCurrent()

        follower.cancel()
        follower.join()
        release.complete(Unit)
        leader.await()

        assertEquals(DuskPhase.CLOSING, reentrantPhase)
        assertTrue(follower.isCancelled)
        assertEquals(DuskPhase.CLOSED, runtime.snapshot().phase)
    }

    @Test
    fun cancellationAfterLastPluginReturnsStillRollsBack() = runTest {
        var closes = 0
        val plugin = plugin("last") {
            kotlinx.coroutines.currentCoroutineContext()[Job]!!.cancel()
            Service { closes++ }
        }
        val creator = async { Dusk.create { install(plugin, Unit) } }

        assertFailsWith<CancellationException> { creator.await() }

        assertEquals(1, closes)
    }
}
