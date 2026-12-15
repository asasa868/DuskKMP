/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:24"
 * @version 0.1.0-alpha01
 * @description 验证首屏幂等、后台拒绝和撤销解绑。
 */
package io.github.asasa868.dusk.telemetry.jank

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.telemetry.event.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

class FrameTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun marksOnce() = runTest {
        val runtime = Dusk.create { install(TelemetryPlugin, TelemetryConfig()) }
        val service = runtime.service(TelemetryPlugin.key)
        service.activate()
        var marks = 0
        var stops = 0
        val window = object : WindowRef {
            override val metric = "demo.frames"
            override var foreground = true
            override fun listen(scope: CoroutineScope, frame: (Long) -> Unit): () -> Unit = { stops++ }
            override fun fullyDrawn() { marks++ }
        }
        val monitor = FrameMonitor(service, this)
        assertIs<Outcome.Unsupported>(monitor.start(window))
        service.setConsent(true)
        window.foreground = false
        assertIs<Outcome.Unsupported>(monitor.start(window))
        window.foreground = true
        assertIs<Outcome.Value<Unit>>(monitor.start(window))
        repeat(2) { assertIs<Outcome.Value<Unit>>(monitor.reportFullyDrawn()) }
        service.setConsent(false)
        runCurrent()
        assertEquals(1, marks)
        assertEquals(1, stops)
        assertIs<Outcome.Unsupported>(monitor.reportFullyDrawn())
        monitor.stop()
        runtime.close()
    }
}
