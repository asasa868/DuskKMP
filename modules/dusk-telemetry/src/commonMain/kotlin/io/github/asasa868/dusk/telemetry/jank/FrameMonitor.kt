/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:24"
 * @version 0.1.0-alpha01
 * @description 帧监听仅绑定前台窗口，在授权变化和离开组合时解除。
 */
package io.github.asasa868.dusk.telemetry.jank

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.telemetry.DuskTelemetry
import io.github.asasa868.dusk.telemetry.event.AnalyticsEvent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

public interface WindowRef {
    public val metric: String
    public val foreground: Boolean
    public fun listen(scope: CoroutineScope, frame: (Long) -> Unit): () -> Unit
    public fun fullyDrawn()
}

/** 每个实例仅标记一次首屏。所有启停操作在宿主界面线程调用。 */
public class FrameMonitor(private val telemetry: DuskTelemetry, private val scope: CoroutineScope) {
    private var active: WindowRef? = null
    private var subscription: Job? = null
    private var drawn = false
    private var ticket = 0L
    private fun unavailable(): Outcome<Unit> = Outcome.Unsupported("frames", "尚未授权或窗口不在前台")
    public fun start(window: WindowRef): Outcome<Unit> {
        stop()
        val epoch = telemetry.epoch.value
        if (epoch % 2L == 0L || !window.foreground || !scope.isActive) return unavailable()
        val cancel = try {
            window.listen(scope) { duration ->
                if (window.foreground && telemetry.epoch.value == epoch) scope.launch {
                    if (active === window && window.foreground) telemetry.submit(epoch,
                        AnalyticsEvent(window.metric, mapOf("nanos" to duration.toString())))
                }
            }
        } catch (_: Exception) { return Outcome.Failure(DuskFailure("无法订阅窗口帧", "frame_start")) }
        active = window
        ticket = epoch
        subscription = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try { telemetry.epoch.first { it != epoch } }
            finally { cancel() }
        }
        return Outcome.Value(Unit)
    }
    public fun stop() {
        active = null
        subscription?.cancel()
        subscription = null
    }
    public fun reportFullyDrawn(): Outcome<Unit> {
        val window = active ?: return unavailable()
        if (ticket != telemetry.epoch.value || !window.foreground || subscription?.isActive != true) return unavailable()
        if (!drawn) {
            try { window.fullyDrawn() } catch (_: Exception) { return Outcome.Failure(DuskFailure("首屏标记失败", "frame_draw")) }
            drawn = true
            val epoch = ticket
            scope.launch { telemetry.submit(epoch, AnalyticsEvent(window.metric + ".fully_drawn")) }
        }
        return Outcome.Value(Unit)
    }
}

@Composable internal expect fun platformWindow(resumed: Boolean): WindowRef?

@Composable public fun MonitorFrames(telemetry: DuskTelemetry) {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val epoch by telemetry.epoch.collectAsState()
    val window = platformWindow(state == Lifecycle.State.RESUMED)
    val scope = rememberCoroutineScope()
    val monitor = remember(telemetry) { FrameMonitor(telemetry, scope) }
    LaunchedEffect(window, state, epoch, monitor) {
        if (window != null && state == Lifecycle.State.RESUMED && monitor.start(window) is Outcome.Value) {
            try {
                withFrameNanos { }
                monitor.reportFullyDrawn()
                awaitCancellation()
            } finally { monitor.stop() }
        }
    }
}
