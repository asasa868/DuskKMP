/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:22"
 * @version 0.1.0-alpha01
 * @description 使用虚拟时间区分持续可见、撤销、卸载与去重。
 */
package io.github.asasa868.dusk.telemetry.compose

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

class ExposureTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun continuousOnly() = runTest {
        val set = Exposures()
        var visible = true
        var count = 0
        fun enter() = launch { set.observe("card", 500, { visible }) { count++ } }
        val first = enter()
        advanceTimeBy(499)
        assertEquals(0, count)
        first.cancelAndJoin()
        enter()
        advanceTimeBy(300)
        visible = false
        advanceUntilIdle()
        assertEquals(0, count)
        visible = true
        enter().join()
        enter().join()
        assertEquals(1, count)
    }
}
