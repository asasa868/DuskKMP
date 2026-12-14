package io.github.asasa868.dusk.core

import io.github.asasa868.dusk.core.plugin.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class HostActivationTest {
    private val events = mutableListOf<String>()
    private inner class Service(val id: String) : DuskService() {
        override suspend fun close() {
            events += "-$id"
            if (id == "broken") error("隐私")
        }
    }
    private inner class Plugin(
        override val key: ServiceKey<Service>,
        override val dependencies: Set<ServiceKey<*>> = emptySet(),
        val action: suspend () -> Unit = {},
    ) : DuskPlugin<Unit, Service> {
        override fun freeze(configuration: Unit) = Unit
        override suspend fun create(context: DuskContext, configuration: Unit): ResourceBinding<Service> {
            dependencies.forEach { context.service(it) }
            action()
            events += key.name
            return ResourceBinding(Service(key.name))
        }
    }
    private val root = Plugin(ServiceKey("root"))
    private val late = Plugin(ServiceKey("late"), setOf(root.key)) { yield() }
    private fun plan() = PluginPlan().apply {
        preset(root, Unit)
        replace(root, Unit)
        install(late, Unit)
        stage(late.key, InitStage.DEFERRED)
    }

    @Test fun hostSharesOnlyItsOwnRuntimeAndActivation() = runTest {
        val host = DuskHost(ProcessRole.MAIN)
        val runtime = host.initialize(plan = plan())
        assertSame(runtime, host.initialize(plan = plan()))
        assertEquals(listOf("root"), runtime.snapshot().installedPlugins)
        val reports = List(8) { async { host.activateDeferred() } }.awaitAll()
        assertTrue(reports.all { it.success })
        assertEquals("late", host.service(late.key).id)
        assertEquals(listOf("root", "late"), runtime.snapshot().installedPlugins)
        assertEquals(PluginSource.REPLACEMENT, host.initializationSnapshot().entries.first().source)
        host.close()
        host.close()
        assertEquals(listOf("root", "late", "-late", "-root"), events)
        assertFails { host.service(root.key) }
    }

    @Test fun rejectsInvalidStageAndUnknownRoleBeforeCreation() = runTest {
        assertFails { DuskHost(ProcessRole.MAIN).initialize(plan = plan().apply {
            stage(root.key, InitStage.DEFERRED)
            stage(late.key, InitStage.STARTUP)
        }) }
        assertFails { DuskHost(ProcessRole.UNKNOWN).initialize(plan = plan()) }
        assertFails { DuskHost(ProcessRole.MAIN).initialize(plan = plan().apply { disable(root.key) }) }
        assertTrue(events.isEmpty())
    }

    @Test fun secondaryProcessSkipsMainOnlyAndRejectsMissingDependency() = runTest {
        val host = DuskHost(ProcessRole.SECONDARY)
        val runtime = host.initialize(plan = plan().apply {
            stage(late.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        })
        assertTrue(host.activateDeferred().installed.isEmpty())
        assertEquals(PluginInstallState.SKIPPED, host.initializationSnapshot().entries.last().state)
        assertEquals(listOf("root"), runtime.snapshot().installedPlugins)
        host.close()
        assertFails { DuskHost(ProcessRole.SECONDARY).initialize(plan = plan().apply {
            stage(root.key, InitStage.STARTUP, ProcessPolicy.MAIN_ONLY)
        }) }
        assertEquals(listOf("root", "-root"), events)
    }

    @Test fun cancelledActivationRollsBackOnlyNewServices() = runTest {
        val host = DuskHost(ProcessRole.MAIN)
        val broken = Plugin(ServiceKey("broken"))
        val stop = Plugin(ServiceKey("stop")) { throw CancellationException("隐私") }
        host.initialize(plan = plan().apply {
            for (plugin in listOf(broken, stop)) {
                install(plugin, Unit)
                stage(plugin.key, InitStage.DEFERRED)
            }
        })
        assertFailsWith<CancellationException> { host.activateDeferred() }
        assertEquals("root", host.service(root.key).id)
        assertEquals(listOf("broken"), host.initializationSnapshot().rollbackFailedKeys)
        assertEquals(listOf(PluginInstallState.INSTALLED, PluginInstallState.ROLLED_BACK,
            PluginInstallState.ROLLED_BACK, PluginInstallState.FAILED), host.initializationSnapshot().entries.map { it.state })
        assertFalse(host.initializationSnapshot().toString().contains("隐私"))
        host.close()
        assertEquals(listOf("root", "late", "broken", "-broken", "-late", "-root"), events)
    }
}
