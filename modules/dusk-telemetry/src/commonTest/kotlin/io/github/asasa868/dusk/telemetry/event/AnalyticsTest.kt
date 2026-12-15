/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:22"
 * @version 0.1.0-alpha01
 * @description 验证预丢弃、配置冻结、输出端增删、崩溃隔离和撤销。
 */
package io.github.asasa868.dusk.telemetry.event

import io.github.asasa868.dusk.core.Dusk
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class AnalyticsTest {
    @Test fun privacyAndSinks() = runTest {
        val received = mutableListOf<String>()
        val sink = AnalyticsSink { received += it.name }
        val sinks = mutableListOf(sink)
        val runtime = Dusk.create { install(TelemetryPlugin, TelemetryConfig(sinks,
            listOf(CrashReporter { error("隔离") }, CrashReporter { received += "crash" }))) }
        sinks.clear()
        val service = runtime.service(TelemetryPlugin.key)
        service.setConsent(true)
        service.screen("before")
        service.reportCrash(Exception())
        assertTrue(received.isEmpty())
        service.activate()
        service.screen("detail")
        val old = service.epoch.value
        service.removeSink(sink)
        service.screen("gone")
        service.addSink(sink)
        service.addSink(sink)
        service.reportCrash(Exception())
        service.setConsent(false)
        service.reportCrash(Exception())
        service.track(AnalyticsEvent("lost"))
        service.setConsent(true)
        service.submit(old, AnalyticsEvent("stale"))
        service.track(AnalyticsEvent("ok"))
        assertFailsWith<IllegalArgumentException> { service.track(AnalyticsEvent("invalid", mapOf("password" to "bad"))) }
        assertEquals(listOf("dusk.screen.detail", "crash", "ok"), received)
        runtime.close()
        assertFalse(service.hasConsent)
    }
}
