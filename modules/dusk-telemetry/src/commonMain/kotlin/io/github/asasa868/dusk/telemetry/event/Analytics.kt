/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:22"
 * @version 0.1.0-alpha01
 * @description 事件与输出端使用强类型契约，输出端由调用方持有。
 */
package io.github.asasa868.dusk.telemetry.event

import io.github.asasa868.dusk.logging.TelemetryEvent

public data class AnalyticsEvent(public val name: String, public val properties: Map<String, String> = emptyMap())
public fun interface AnalyticsSink { public fun emit(event: TelemetryEvent) }
public fun interface CrashReporter { public fun report(error: Throwable) }

public interface Analytics {
    public suspend fun setConsent(granted: Boolean)
    public fun addSink(sink: AnalyticsSink)
    public fun removeSink(sink: AnalyticsSink)
    public suspend fun track(event: AnalyticsEvent)
    public suspend fun screen(name: String)
    public fun reportCrash(error: Throwable)
}
