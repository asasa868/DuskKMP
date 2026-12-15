/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 检查示例提供器保留两个渠道并拒绝无效事件。
 */
package io.github.asasa868.dusk.recipes.di

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AnalyticsModuleTest {
    @Test fun providerDispatchesOncePerSink() {
        val counter = CounterSink()
        val received = mutableListOf<String>()
        val recording = object : AnalyticsSink {
            override val name = "recording"
            override fun track(event: String) { received += event }
        }
        val registry = AnalyticsModule.registry(setOf(recording, counter))
        assertThrows(IllegalArgumentException::class.java) { registry.track(" ") }
        registry.track("open")
        assertEquals(1, counter.total)
        assertEquals(listOf("open"), received)
    }
}
