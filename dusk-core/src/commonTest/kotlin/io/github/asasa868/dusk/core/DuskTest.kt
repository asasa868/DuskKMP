@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.asasa868.dusk.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** 只以公开接口验证实例、安装和释放不变量。 */
class DuskTest {
    private class Resource(val name: String, val events: MutableList<String>, val fails: Boolean = false) : DuskService() {
        var closes = 0
        override suspend fun close() {
            closes++
            events += name
            if (fails) error("释放故障")
        }
    }

    private data class Config(var value: Int = 1)

    private class Plugin(
        name: String,
        private val events: MutableList<String> = mutableListOf(),
        private val failCreation: Boolean = false,
        private val failClose: Boolean = false,
        private val borrowed: Boolean = false,
    ) : DuskPlugin<Config, Resource> {
        override val key = ServiceKey<Resource>(name)
        override var dependencies: Set<ServiceKey<*>> = emptySet()
        var creates = 0
        var frozenValue = 0
        override fun freeze(configuration: Config) = configuration.copy()
        override fun validate(configuration: Config) { require(configuration.value > 0) }
        override suspend fun create(context: DuskContext, configuration: Config): ResourceBinding<Resource> {
            creates++
            dependencies.forEach { context.service(it) }
            frozenValue = configuration.value
            if (failCreation) error("安装故障")
            return ResourceBinding(Resource(key.name, events, failClose), if (borrowed) ResourceOwnership.BORROWED else ResourceOwnership.OWNED)
        }
    }

    @Test
    fun instancesOwnIndependentScopesAndResources() = runTest {
        val events = mutableListOf<String>()
        val plugin = Plugin("sample", events)
        val first = Dusk.create { install(plugin, Config()) }
        val second = Dusk.create { install(plugin, Config()) }
        val firstResource = first.service(plugin.key)
        val secondResource = second.service(plugin.key)

        first.close()
        first.close()

        assertEquals(1, firstResource.closes)
        assertEquals(0, secondResource.closes)
        assertEquals(DuskPhase.READY, second.snapshot().phase)
        assertTrue(second.scope.coroutineContext[Job]!!.isActive)
        assertFailsWith<IllegalStateException> { first.service(plugin.key) }
        second.close()
    }

    @Test
    fun duplicateNamesIncludingDifferentKeyObjectsFailBeforeCreation() = runTest {
        val first = Plugin("same")
        val second = Plugin("same")

        val failure = assertFailsWith<DuskInitializationException> {
            Dusk.create { install(first, Config()); install(second, Config()) }
        }

        assertEquals(InitializationStage.CONFIGURATION, failure.stage)
        assertEquals(0, first.creates + second.creates)
    }

    @Test
    fun swallowedConfigurationErrorStillPoisonsBuilder() = runTest {
        val plugin = Plugin("same")

        assertFailsWith<DuskInitializationException> {
            Dusk.create {
                install(plugin, Config())
                try { install(plugin, Config()) } catch (_: IllegalArgumentException) {}
            }
        }

        assertEquals(0, plugin.creates)
    }

    @Test
    fun missingDependencyAndCyclesFailBeforeCreation() = runTest {
        val first = Plugin("first")
        val second = Plugin("second")
        first.dependencies = setOf(second.key)
        assertFailsWith<DuskInitializationException> { Dusk.create { install(first, Config()) } }
        second.dependencies = setOf(first.key)

        assertFailsWith<DuskInitializationException> { Dusk.create { install(first, Config()); install(second, Config()) } }

        assertEquals(0, first.creates + second.creates)
    }

    @Test
    fun allConfigurationsAndEnvironmentAreValidatedBeforeResources() = runTest {
        val first = Plugin("first")
        val second = Plugin("second")

        assertFailsWith<DuskInitializationException> { Dusk.create { install(first, Config()); install(second, Config(0)) } }
        assertFailsWith<DuskInitializationException> { Dusk.create(DuskEnvironment(closeTimeoutMillis = 0)) { install(first, Config()) } }

        assertEquals(0, first.creates + second.creates)
    }

    @Test
    fun configurationIsFrozenAndBuilderCannotBeReused() = runTest {
        val plugin = Plugin("frozen")
        val config = Config(7)
        lateinit var captured: DuskBuilder
        val runtime = Dusk.create {
            captured = this
            install(plugin, config)
            config.value = 99
        }

        assertEquals(7, plugin.frozenValue)
        assertFailsWith<IllegalStateException> { captured.install(Plugin("late"), Config()) }
        runtime.close()
    }

    @Test
    fun dependenciesDetermineOrderAndOwnedResourcesCloseInReverse() = runTest {
        val events = mutableListOf<String>()
        val first = Plugin("first", events)
        val second = Plugin("second", events)
        second.dependencies = setOf(first.key)
        val runtime = Dusk.create { install(second, Config()); install(first, Config()) }

        assertEquals(listOf("first", "second"), runtime.snapshot().installedPlugins)
        runtime.close()

        assertEquals(listOf("second", "first"), events)
    }

    @Test
    fun failedInstallationRollsBackAndReportsRollbackFailures() = runTest {
        val events = mutableListOf<String>()
        val first = Plugin("first", events)
        val second = Plugin("second", events, failClose = true)
        val third = Plugin("third", events, failCreation = true)

        val failure = assertFailsWith<DuskInitializationException> {
            Dusk.create { install(first, Config()); install(second, Config()); install(third, Config()) }
        }

        assertEquals(InitializationStage.INSTALLATION, failure.stage)
        assertEquals("third", failure.pluginName)
        assertEquals(listOf("second", "first"), events)
        assertEquals(listOf("second"), failure.rollbackFailedKeys)
    }

    @Test
    fun borrowedResourcesSurviveCloseAndFailure() = runTest {
        val events = mutableListOf<String>()
        val borrowed = Plugin("borrowed", events, borrowed = true)
        val runtime = Dusk.create { install(borrowed, Config()) }
        val resource = runtime.service(borrowed.key)

        runtime.close()
        assertFailsWith<DuskInitializationException> {
            Dusk.create { install(borrowed, Config()); install(Plugin("broken", failCreation = true), Config()) }
        }

        assertEquals(0, resource.closes)
        assertTrue(events.isEmpty())
        resource.close()
        assertEquals(1, resource.closes)
    }

    @Test
    fun concurrentCloseRunsOnceAndPreservesFailureResult() = runTest {
        val plugin = Plugin("broken", failClose = true)
        val runtime = Dusk.create { install(plugin, Config()) }
        val resource = runtime.service(plugin.key)

        val results = List(20) { async { runCatching { runtime.close() }.exceptionOrNull() } }.awaitAll()

        assertEquals(1, resource.closes)
        assertTrue(results.all { it is DuskCloseException })
        assertEquals(listOf("broken"), runtime.snapshot().failedClosures)
        assertEquals(DuskPhase.CLOSED, runtime.snapshot().phase)
        assertFailsWith<DuskCloseException> { runtime.close() }
    }

    @Test
    fun closingCancelsOwnedScopeButNotBorrowedServices() = runTest {
        val environment = DuskEnvironment(dispatchers = DuskDispatchers(StandardTestDispatcher(testScheduler)))
        val runtime = Dusk.create(environment)
        val started = CompletableDeferred<Unit>()
        var stopped = false
        val worker = runtime.scope.launch {
            try { started.complete(Unit); awaitCancellation() } finally { stopped = true }
        }
        runCurrent()
        started.await()

        runtime.close()

        assertTrue(stopped)
        assertTrue(worker.isCancelled)
        assertFalse(runtime.scope.coroutineContext[Job]!!.isActive)
    }

    @Test
    fun closeTimeoutReportsFailureAndContinuesOtherResources() = runTest {
        val events = mutableListOf<String>()
        val first = Plugin("first", events)
        val key = ServiceKey<DuskService>("slow")
        val slow = object : DuskPlugin<Unit, DuskService> {
            override val key = key
            override fun freeze(configuration: Unit) = configuration
            override suspend fun create(context: DuskContext, configuration: Unit): ResourceBinding<DuskService> =
                ResourceBinding(object : DuskService() { override suspend fun close() { awaitCancellation() } })
        }
        val runtime = Dusk.create(DuskEnvironment(closeTimeoutMillis = 10)) { install(first, Config()); install(slow, Unit) }

        val failure = assertFailsWith<DuskCloseException> { runtime.close() }

        assertEquals(listOf("slow"), failure.failedKeys)
        assertEquals(listOf("first"), events)
    }

    @Test
    fun cancellationDuringCreationRollsBackWithoutConvertingCancellation() = runTest {
        val events = mutableListOf<String>()
        val first = Plugin("first", events)
        val broken = object : DuskPlugin<Unit, Resource> {
            override val key = ServiceKey<Resource>("cancelled")
            override fun freeze(configuration: Unit) = configuration
            override suspend fun create(context: DuskContext, configuration: Unit): ResourceBinding<Resource> {
                throw CancellationException("取消安装")
            }
        }

        assertFailsWith<CancellationException> { Dusk.create { install(first, Config()); install(broken, Unit) } }

        assertEquals(listOf("first"), events)
    }

    @Test
    fun unknownOrSameNamedForeignKeyCannotRetrieveService() = runTest {
        val plugin = Plugin("known")
        val runtime = Dusk.create { install(plugin, Config()) }

        assertSame(runtime.service(plugin.key), runtime.service(plugin.key))
        assertFailsWith<IllegalStateException> { runtime.service(ServiceKey<Resource>("known")) }
        assertFailsWith<IllegalStateException> { runtime.service(ServiceKey<Resource>("missing")) }
        assertEquals(listOf("known"), runtime.snapshot().installedPlugins)
        runtime.close()
    }
}
