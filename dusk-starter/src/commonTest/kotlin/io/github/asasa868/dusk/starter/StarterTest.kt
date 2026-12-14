package io.github.asasa868.dusk.starter

import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.core.MemoryKeyValueStore
import io.github.asasa868.dusk.logging.Logging
import io.github.asasa868.dusk.logging.Telemetry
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

    @Test
    fun aggregateExposesStorageAndTelemetryWithoutAutomaticActivation() = runTest {
        assertEquals("telemetry", Telemetry.key.name)
        val store = MemoryKeyValueStore()
        try {
            store.put("probe", "value")
            assertEquals("value", store.get("probe"))
        } finally {
            store.close()
        }
        val runtime = Dusk.create {}
        try { assertTrue(runtime.snapshot().installedPlugins.isEmpty()) }
        finally { runtime.close() }
    }
}
