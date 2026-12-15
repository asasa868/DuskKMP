/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:12"
 * @version 0.1.0-alpha01
 * @description 网页复用公共断言并额外验证调度器虚拟时间下的事件等待。
 */
package io.github.asasa868.dusk.testing

import io.github.asasa868.dusk.testing.harness.DuskEventRecorder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.assertEquals
import kotlin.test.Test

class WasmTestingTest {
    @Test fun browserRecorderUsesSharedAssertions() = runTest {
        val recorder = DuskEventRecorder<Int>()
        launch {
            delay(20)
            recorder.record(1)
            delay(30)
            recorder.record(2)
        }
        assertEquals(listOf(1, 2), recorder.awaitCount(2, 200))
        recorder.assertSequence(listOf(1, 2))
        assertEquals(50L, testScheduler.currentTime)
    }
}
