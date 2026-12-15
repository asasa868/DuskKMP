package io.github.asasa868.dusk.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ConfigurationDiagnosticTest {
    private class Service : DuskService() { override suspend fun close() {} }

    @Test
    fun invalidPluginConfigurationIdentifiesModuleAndStageBeforeAnyCreation() = runTest {
        var creations = 0
        val plugin = object : DuskPlugin<Unit, Service> {
            override val key = ServiceKey<Service>("invalid-network")
            override fun freeze(configuration: Unit) = configuration
            override fun validate(configuration: Unit) { error("非法配置") }
            override suspend fun create(context: DuskContext, configuration: Unit): ResourceBinding<Service> {
                creations++
                return ResourceBinding(Service())
            }
        }

        val failure = assertFailsWith<DuskInitializationException> { Dusk.create { install(plugin, Unit) } }

        assertEquals(InitializationStage.CONFIGURATION, failure.stage)
        assertEquals("invalid-network", failure.pluginName)
        assertEquals(0, creations)
    }

    @Test
    fun validationCancellationRemainsCancellation() = runTest {
        val plugin = object : DuskPlugin<Unit, Service> {
            override val key = ServiceKey<Service>("cancelled-plugin")
            override fun freeze(configuration: Unit) = configuration
            override fun validate(configuration: Unit) { throw CancellationException("主动取消") }
            override suspend fun create(context: DuskContext, configuration: Unit) = ResourceBinding(Service())
        }

        assertFailsWith<CancellationException> { Dusk.create { install(plugin, Unit) } }
    }
}
