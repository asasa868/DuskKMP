package io.github.asasa868.dusk.starter

import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.logging.Logging
import io.github.asasa868.dusk.network.Network
import io.github.asasa868.dusk.state.LoadState
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 聚合依赖可见性与零自动安装的行为约束。 */
class StarterTest {
    @Test
    fun aggregateExportsFourModulesWithoutInstallingServices() = runTest {
        assertEquals("network", Network.key.name)
        assertEquals("logging", Logging.key.name)
        assertEquals(LoadState.Idle, LoadState.Idle)
        val runtime = Dusk.create {}
        try { assertTrue(runtime.snapshot().installedPlugins.isEmpty()) }
        finally { runtime.close() }
    }
}
