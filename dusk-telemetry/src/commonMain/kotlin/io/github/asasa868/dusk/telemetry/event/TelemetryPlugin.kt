/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:22"
 * @version 0.1.0-alpha01
 * @description 冻结安装参数，复用原遥测服务的敏感字段过滤与时间源。
 */
package io.github.asasa868.dusk.telemetry.event

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.logging.*
import io.github.asasa868.dusk.telemetry.DuskTelemetry
import kotlinx.coroutines.flow.MutableStateFlow

public data class TelemetryConfig(
    public val sinks: List<AnalyticsSink> = emptyList(),
    public val reporters: List<CrashReporter> = emptyList(),
    public val sensitiveKeys: Set<String> = emptySet(),
    public val sensitiveValues: Set<String> = emptySet(),
)

public object TelemetryPlugin : DuskPlugin<TelemetryConfig, DuskTelemetry> {
    override val key: ServiceKey<DuskTelemetry> = ServiceKey("analytics")
    override fun freeze(configuration: TelemetryConfig): TelemetryConfig = configuration.copy(
        sinks = configuration.sinks.distinct(), reporters = configuration.reporters.distinct(),
        sensitiveKeys = configuration.sensitiveKeys.toSet(), sensitiveValues = configuration.sensitiveValues.toSet(),
    )
    override suspend fun create(context: DuskContext, configuration: TelemetryConfig): ResourceBinding<DuskTelemetry> {
        val targets = MutableStateFlow(configuration.sinks)
        val config = TelemetryConfiguration(sensitiveKeys = configuration.sensitiveKeys,
            sensitiveValues = configuration.sensitiveValues, sink = object : TelemetrySink {
                override fun emit(event: TelemetryEvent) {
                    targets.value.forEach { target -> runCatching { target.emit(event.copy(properties = event.properties.toMap())) } }
                }
                override suspend fun close() { targets.value = emptyList() }
            }, sinkOwnership = ResourceOwnership.OWNED)
        Telemetry.validate(config)
        return ResourceBinding(DuskTelemetry(Telemetry.create(context, config).service, targets, configuration.reporters))
    }
}
