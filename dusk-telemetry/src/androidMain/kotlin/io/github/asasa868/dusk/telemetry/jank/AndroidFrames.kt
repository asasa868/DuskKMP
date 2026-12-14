/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:24"
 * @version 0.1.0-alpha01
 * @description 安卓只上报系统判定的掉帧并调用活动首屏标记。
 */
package io.github.asasa868.dusk.telemetry.jank

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.metrics.performance.JankStats
import kotlinx.coroutines.CoroutineScope

@Composable internal actual fun platformWindow(resumed: Boolean): WindowRef? {
    val activity = LocalActivity.current ?: return null
    return remember(activity, resumed) { object : WindowRef {
        override val metric = "dusk.android.jank"
        override val foreground get() = resumed && !activity.isFinishing && !activity.isDestroyed && activity.window.decorView.isAttachedToWindow
        override fun listen(scope: CoroutineScope, frame: (Long) -> Unit): () -> Unit {
            val stats = JankStats.createAndTrack(activity.window) { if (it.isJank) frame(it.frameDurationUiNanos) }
            return { stats.isTrackingEnabled = false }
        }
        override fun fullyDrawn() = activity.reportFullyDrawn()
    } }
}
