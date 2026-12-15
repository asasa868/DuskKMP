package io.github.asasa868.dusk.logging

import io.github.asasa868.dusk.core.DuskContext
import io.github.asasa868.dusk.core.DuskPlugin
import io.github.asasa868.dusk.core.DuskResource
import io.github.asasa868.dusk.core.DuskService
import io.github.asasa868.dusk.core.ResourceBinding
import io.github.asasa868.dusk.core.ResourceOwnership
import io.github.asasa868.dusk.core.ServiceKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Instant

/** 宿主显式提交的事件；框架不读取界面、网络请求、设备或崩溃数据。 */
public data class TelemetryEvent(
    public val name: String,
    public val properties: Map<String, String> = emptyMap(),
    public val occurredAt: Instant,
)

/** 同步事件输出端；回调失败向调用方传播，不写入隐式队列。 */
public interface TelemetrySink : DuskResource {
    /** 交付一个明确事件。 */
    public fun emit(event: TelemetryEvent)
}

/** 同意门控默认关闭；移除输出端视为禁用，不保留离线事件。 */
public data class TelemetryConfiguration(
    public val consent: Boolean = false,
    public val enabled: Boolean = true,
    public val sink: TelemetrySink? = null,
    public val sinkOwnership: ResourceOwnership = ResourceOwnership.BORROWED,
    public val sensitiveKeys: Set<String> = emptySet(),
    public val sensitiveValues: Set<String> = emptySet(),
)

/** 显式隐私门控和手动事件出口，不自动采集或缓存数据。 */
public object Telemetry : DuskPlugin<TelemetryConfiguration, DuskTelemetry> {
    override val key: ServiceKey<DuskTelemetry> = ServiceKey("telemetry")

    override fun freeze(configuration: TelemetryConfiguration): TelemetryConfiguration = configuration.copy(
        sensitiveKeys = configuration.sensitiveKeys.toSet(),
        sensitiveValues = configuration.sensitiveValues.toSet(),
    )

    override fun validate(configuration: TelemetryConfiguration) {
        require(configuration.sensitiveKeys.none { it.isBlank() } && configuration.sensitiveValues.none { it.isEmpty() }) {
            "敏感字段名或值配置无效"
        }
    }

    override suspend fun create(context: DuskContext, configuration: TelemetryConfiguration): ResourceBinding<DuskTelemetry> =
        ResourceBinding(DuskTelemetry(context, configuration))
}

/** 实例隔离、默认不采集的显式遥测服务。 */
public class DuskTelemetry internal constructor(
    private val context: DuskContext,
    private val configuration: TelemetryConfiguration,
) : DuskService() {
    private val sink = configuration.sink
    private val ownsSink = sink != null && configuration.sinkOwnership == ResourceOwnership.OWNED
    private val gate = Mutex()
    private val deniedKeys = configuration.sensitiveKeys + setOf(
        "authorization", "cookie", "password", "token", "secret", "apikey", "url", "uri", "body",
    )
    private val sensitiveValues = configuration.sensitiveValues.sortedByDescending { it.length }

    /** 同意与关闭状态放在不可变快照里，跨线程读取不会看到撕裂或陈旧值。 */
    private data class GateState(val closed: Boolean = false, val consent: Boolean = false)
    private val state = MutableStateFlow(
        GateState(consent = configuration.consent && configuration.enabled && sink != null),
    )

    /** 当前同意门控；撤销立即停止后续投递，不补发历史事件。 */
    public val hasConsent: Boolean get() = state.value.consent && !state.value.closed

    /** 设置运行期同意；配置在关闭状态时不能重新激活。 */
    public suspend fun setConsent(granted: Boolean) {
        ensureServiceActive()
        gate.withLock {
            check(!state.value.closed) { "遥测服务已关闭" }
            state.update { it.copy(consent = granted && configuration.enabled && sink != null) }
        }
    }

    /** 显式发送一个手动事件；禁用/未同意时丢弃，不缓存或回放。 */
    public suspend fun track(name: String, properties: Map<String, String> = emptyMap()) {
        ensureServiceActive()
        require(name.matches(Regex("[a-zA-Z][a-zA-Z0-9_.-]{0,127}"))) { "事件名格式无效" }
        gate.withLock {
            check(!state.value.closed) { "遥测服务已关闭" }
            if (!state.value.consent) return
            val safeProperties = properties.entries.associate { (key, value) ->
                require(key.matches(Regex("[a-zA-Z][a-zA-Z0-9_.-]{0,63}"))) { "事件字段名格式无效" }
                val normalized = key.lowercase().filter { it.isLetterOrDigit() }
                require(deniedKeys.none { normalized.contains(it.lowercase().filter(Char::isLetterOrDigit)) }) {
                    "事件不得包含凭据、地址或正文类字段"
                }
                key to sensitiveValues.fold(value) { text, secret -> text.replace(secret, "[已脱敏]") }
            }
            sink!!.emit(TelemetryEvent(name, safeProperties.toMap(), context.environment.clock.now()))
        }
    }

    /** 关闭门控并释放被框架拥有的输出端；借用输出端不受影响。 */
    override suspend fun close() {
        gate.withLock {
            if (!state.value.closed) {
                state.value = GateState(closed = true, consent = false)
                if (ownsSink) sink!!.close()
            }
        }
    }
}

