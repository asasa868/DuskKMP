package io.github.asasa868.dusk.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** 验证显式覆盖及禁装在资源创建前完成，不能绕过类型化键与依赖校验。 */
class AssemblyTest {
    private class Service(val value: Int) : DuskService() {
        var closes = 0
        override suspend fun close() { closes++ }
    }

    private class Plugin(name: String, override val key: ServiceKey<Service> = ServiceKey(name)) : DuskPlugin<Int, Service> {
        override var dependencies: Set<ServiceKey<*>> = emptySet()
        var creates = 0
        override fun freeze(configuration: Int): Int = configuration
        override fun validate(configuration: Int) { require(configuration > 0) }
        override suspend fun create(context: DuskContext, configuration: Int): ResourceBinding<Service> {
            creates++
            return ResourceBinding(Service(configuration))
        }
    }

    @Test
    fun replaceCreatesOnlyTheFinalConfigurationAndClosesItOnce() = runTest {
        val plugin = Plugin("assembly")
        val runtime = Dusk.create { install(plugin, 1); replace(plugin, 7) }
        val service = runtime.service(plugin.key)
        assertEquals(7, service.value)
        assertEquals(1, plugin.creates)
        runtime.close()
        runtime.close()
        assertEquals(1, service.closes)
    }

    @Test
    fun replaceAcceptsADifferentPluginObjectSharingTheSameTypedKey() = runTest {
        val key = ServiceKey<Service>("shared")
        val first = Plugin("shared", key)
        val replacement = Plugin("shared", key)
        val runtime = Dusk.create { install(first, 2); replace(replacement, 5) }

        assertEquals(5, runtime.service(key).value)
        assertEquals(0, first.creates)
        assertEquals(1, replacement.creates)
        runtime.close()
    }

    @Test
    fun disableIsIdempotentAndAllowsExplicitReinstall() = runTest {
        val plugin = Plugin("assembly")
        val runtime = Dusk.create { install(plugin, 1); disable(plugin.key); disable(plugin.key); install(plugin, 3) }
        assertEquals(3, runtime.service(plugin.key).value)
        runtime.close()
    }

    @Test
    fun disablingAForeignKeyWithTheSameNameLeavesTheInstalledService() = runTest {
        val plugin = Plugin("assembly")
        val foreignKey = ServiceKey<Service>("assembly")
        val runtime = Dusk.create { install(plugin, 5); disable(foreignKey) }

        assertEquals(5, runtime.service(plugin.key).value)
        runtime.close()
    }

    @Test
    fun swallowedReplacementErrorStillInvalidatesTheBuilder() = runTest {
        val installed = Plugin("installed")
        val foreign = Plugin("foreign")

        val failure = assertFailsWith<DuskInitializationException> {
            Dusk.create {
                install(installed, 1)
                try { replace(foreign, 2) } catch (_: IllegalStateException) {}
            }
        }

        assertEquals(InitializationStage.CONFIGURATION, failure.stage)
        assertEquals("foreign", failure.pluginName)
        assertEquals(0, installed.creates + foreign.creates)
    }

    @Test
    fun disabledDependencyAndForeignReplacementFailWithoutCreatingResources() = runTest {
        val dependency = Plugin("dependency")
        val dependent = Plugin("dependent").apply { dependencies = setOf(dependency.key) }
        assertFailsWith<DuskInitializationException> {
            Dusk.create { install(dependency, 1); install(dependent, 1); disable(dependency.key) }
        }
        assertFailsWith<DuskInitializationException> {
            Dusk.create { install(dependency, 1); replace(Plugin("dependency"), 2) }
        }
        assertFailsWith<DuskInitializationException> {
            Dusk.create { install(dependency, 1); replace(dependency, 0) }
        }
        assertEquals(0, dependency.creates + dependent.creates)
    }
}

