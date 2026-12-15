/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:22"
 * @version 0.1.0-alpha01
 * @description 激活与同意相互独立，跨授权批次的事件直接丢弃。
 */
package io.github.asasa868.dusk.telemetry

import io.github.asasa868.dusk.core.DuskService
import io.github.asasa868.dusk.telemetry.event.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*

public class DuskTelemetry internal constructor(
    private val delegate: io.github.asasa868.dusk.logging.DuskTelemetry,
    private val sinks: MutableStateFlow<List<AnalyticsSink>>,
    private val reporters: List<CrashReporter>,
) : DuskService(), Analytics {
    private val lock = Mutex()
    private var activated = false
    private var granted = false
    private var closed = false
    private val batch = MutableStateFlow(0L)
    internal val epoch = batch.asStateFlow()
    public val hasConsent: Boolean get() = batch.value % 2L == 1L

    private suspend fun refresh() {
        val enabled = activated && granted && !closed
        if (enabled == hasConsent) return
        delegate.setConsent(enabled)
        batch.value++
    }
    public suspend fun activate(): Unit = lock.withLock {
        ensureServiceActive()
        check(!closed)
        activated = true
        refresh()
    }
    override suspend fun setConsent(granted: Boolean): Unit = lock.withLock {
        ensureServiceActive()
        check(!closed)
        this.granted = granted
        refresh()
    }
    override fun addSink(sink: AnalyticsSink) {
        ensureServiceActive()
        sinks.update { (it + sink).distinct() }
    }
    override fun removeSink(sink: AnalyticsSink) {
        ensureServiceActive()
        sinks.update { it - sink }
    }
    override suspend fun track(event: AnalyticsEvent): Unit = submit(batch.value, event)
    internal suspend fun submit(ticket: Long, event: AnalyticsEvent) {
        if (ticket % 2L == 0L) return
        ensureServiceActive()
        lock.withLock { if (ticket == batch.value) delegate.track(event.name, event.properties) }
    }
    override suspend fun screen(name: String): Unit = track(AnalyticsEvent("dusk.screen." + name))
    override fun reportCrash(error: Throwable) {
        ensureServiceActive()
        val ticket = batch.value
        if (!hasConsent) return
        reporters.forEach { reporter -> if (ticket == batch.value) runCatching { reporter.report(error) } }
    }
    override suspend fun close(): Unit = lock.withLock {
        if (!closed) {
            closed = true
            refresh()
            delegate.close()
        }
    }
}
