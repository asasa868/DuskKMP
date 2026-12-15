/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 验证预设来源、独立裁剪、进程过滤和延迟激活。
 */
package io.github.asasa868.dusk.preset

import io.github.asasa868.dusk.core.plugin.*
import io.github.asasa868.dusk.logging.Logging
import io.github.asasa868.dusk.logging.LoggingConfiguration
import io.github.asasa868.dusk.network.NetworkConfiguration
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class FullPresetTest {
    @Test
    fun independentPlansAndDeferredActivation() = runTest {
        val host = DuskHost(ProcessRole.MAIN)
        val trimmed = FullPreset.plan().apply { disable(Logging.key) }
        val second = DuskHost(ProcessRole.SECONDARY)
        try {
            host.initialize(plan = FullPreset.plan())
            val entries = host.initializationSnapshot().entries
            assertTrue(entries.all { it.source == PluginSource.BUILT_IN })
            assertEquals(setOf("logging", "navigation"), entries.filter { it.state == PluginInstallState.INSTALLED }.map { it.key }.toSet())
            assertEquals(setOf("camera", "media"), entries.filter { it.state == PluginInstallState.PENDING }.map { it.key }.toSet())
            assertEquals(setOf("camera", "media"), host.activateDeferred().installed.toSet())
            second.initialize(plan = trimmed)
            assertEquals(setOf("camera", "media"), second.initializationSnapshot().entries.filter { it.state == PluginInstallState.SKIPPED }.map { it.key }.toSet())
            assertTrue(second.initializationSnapshot().entries.none { it.key == "logging" })
        } finally {
            second.close()
            host.close()
        }
    }

    @Test
    fun rejectsDuplicatesAndInsecureNetwork() = runTest {
        val host = DuskHost(ProcessRole.MAIN)
        try {
            assertFails { FullPreset.plan().install(Logging, LoggingConfiguration()) }
            assertFails { host.initialize(plan = FullPreset.plan(FullOptions(network = NetworkConfiguration("http://example.org/")))) }
        } finally {
            host.close()
        }
    }
}
