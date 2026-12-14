/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:24"
 * @version 0.1.0-alpha01
 * @description 从当前组合时钟获取相邻帧间隔，不推断系统掉帧。
 */
package io.github.asasa868.dusk.telemetry.jank

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlin.time.TimeSource

@Composable internal actual fun platformWindow(resumed: Boolean): WindowRef? = remember(resumed) { object : WindowRef {
    override val metric = "dusk.desktop.compose_interval"
    override val foreground = resumed
    private val origin = TimeSource.Monotonic.markNow()
    override fun listen(scope: CoroutineScope, frame: (Long) -> Unit): () -> Unit {
        val job = scope.launch {
            var last = withFrameNanos { it }
            while (isActive) {
                val next = withFrameNanos { it }
                frame(next - last)
                last = next
            }
        }
        return { job.cancel() }
    }
    override fun fullyDrawn() { println("$metric.first_frame_ms=" + origin.elapsedNow().inWholeMilliseconds) }
} }
