/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:35"
 * @version 0.1.0-alpha01
 * @description 安卓主机验证调试配置校验、关闭撤销与禁用态行为。
 */
package io.github.asasa868.dusk.debug

import io.github.asasa868.dusk.core.DuskEnvironment
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.plugin.DuskHost
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.ProcessRole
import io.github.asasa868.dusk.debug.plugin.DebugBuild
import io.github.asasa868.dusk.debug.plugin.DebugConfig
import io.github.asasa868.dusk.debug.plugin.DebugPlugin
import io.github.asasa868.dusk.network.http.DuskNetworkDebugHooks
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DebugAndroidHostTest {
    @Test fun validatesConfigurationBounds() {
        runBlocking {
        val host = DuskHost(ProcessRole.MAIN)
        val badCapacity = PluginPlan().apply {
            install(DebugPlugin, DebugConfig(enabled = true, build = DebugBuild.DEBUG, recordCapacity = 0))
        }
        assertFailsWith<IllegalArgumentException> {
            host.initialize(DuskEnvironment(closeTimeoutMillis = 1_000L), badCapacity)
        }
        val badPreview = PluginPlan().apply {
            install(DebugPlugin, DebugConfig(enabled = true, build = DebugBuild.DEBUG, previewBytes = 65_537))
        }
        assertFailsWith<IllegalArgumentException> {
            DuskHost(ProcessRole.MAIN).initialize(DuskEnvironment(closeTimeoutMillis = 1_000L), badPreview)
        }
        val badUrl = PluginPlan().apply {
            install(DebugPlugin, DebugConfig(enabled = true, build = DebugBuild.DEBUG, allowedBaseUrls = setOf("http://user@x.test")))
        }
        assertFailsWith<IllegalArgumentException> {
            DuskHost(ProcessRole.MAIN).initialize(DuskEnvironment(closeTimeoutMillis = 1_000L), badUrl)
        }
        }
    }

    @Test fun debugLifecycleDetachesOnClose() {
        runBlocking {
        val hooks = DuskNetworkDebugHooks()
        val host = DuskHost(ProcessRole.MAIN)
        val plan = PluginPlan().apply {
            install(DebugPlugin, DebugConfig(
                enabled = true, build = DebugBuild.DEBUG, networkHooks = hooks,
                allowedBaseUrls = setOf("https://fixture.test"),
            ))
        }
        val runtime = host.initialize(DuskEnvironment(closeTimeoutMillis = 1_000L), plan)
        val debug = runtime.service(DebugPlugin.key).debug
        assertTrue(debug.available)
        assertTrue(debug.captureActive)
        assertIs<Outcome.Value<Unit>>(debug.setBaseUrl("https://fixture.test"))
        debug.overrideFlag("k", "v")
        assertEquals("https://fixture.test", debug.baseUrl.value)
        host.close()
        assertFalse(debug.available)
        assertFalse(debug.captureActive)
        assertEquals(null, debug.baseUrl.value)
        assertTrue(debug.flagOverrides().isEmpty())
        val outcome = debug.setBaseUrl("https://fixture.test")
        assertIs<Outcome.Unsupported>(outcome)
        assertTrue(debug.records().value.isEmpty())
        }
    }
}
