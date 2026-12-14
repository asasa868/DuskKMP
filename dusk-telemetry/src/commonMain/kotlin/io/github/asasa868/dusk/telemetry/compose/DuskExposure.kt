/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:22"
 * @version 0.1.0-alpha01
 * @description 按窗口内实际裁剪面积计时，不尝试推断其他窗口或控件遮挡。
 */
package io.github.asasa868.dusk.telemetry.compose

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.asasa868.dusk.telemetry.DuskTelemetry
import io.github.asasa868.dusk.telemetry.event.AnalyticsEvent
import kotlinx.coroutines.delay

public val LocalAnalytics: ProvidableCompositionLocal<DuskTelemetry?> = staticCompositionLocalOf { null }

internal class Exposures {
    private val sent = mutableSetOf<String>()
    suspend fun observe(key: String, minMillis: Long, visible: () -> Boolean, report: suspend () -> Unit) {
        if (!visible() || key in sent) return
        delay(minMillis)
        if (visible() && sent.add(key)) report()
    }
}

public fun Modifier.duskExposure(key: String, props: Map<String, String> = emptyMap(), minMillis: Long = 500): Modifier = composed {
    require(minMillis >= 0 && key.isNotBlank())
    val analytics = LocalAnalytics.current ?: return@composed this
    val ticket by analytics.epoch.collectAsState()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val shown = remember(analytics) { Exposures() }
    val properties by rememberUpdatedState(props)
    var visible by remember { mutableStateOf(false) }
    val batch = ticket
    if (visible && lifecycle == Lifecycle.State.RESUMED && batch % 2L == 1L) {
        LaunchedEffect(key, analytics, batch, minMillis) {
            shown.observe(key, minMillis, { visible && analytics.epoch.value == batch && lifecycle == Lifecycle.State.RESUMED }) {
                analytics.submit(batch, AnalyticsEvent("dusk.exposure", properties + ("key" to key)))
            }
        }
    }
    onGloballyPositioned { visible = it.isAttached && !it.boundsInWindow().isEmpty }
}
