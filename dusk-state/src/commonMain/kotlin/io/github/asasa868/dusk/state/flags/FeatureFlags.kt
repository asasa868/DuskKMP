package io.github.asasa868.dusk.state.flags

import io.github.asasa868.dusk.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

/** 拉取远端配置。 */
public fun interface FeatureFlagSource { public suspend fun load(): Map<String, String> }
/** 持久化开关快照。 */
public interface FeatureFlagStore {
    /** 读取上次成功值。 */
    public suspend fun read(): Map<String, String>?
    /** 在持久化成功后返回。 */
    public suspend fun write(values: Map<String, String>)
}
/** 按键依次合并内置、缓存、远端和运行时覆盖。 */
public class FeatureFlags(
    private val source: FeatureFlagSource, private val store: FeatureFlagStore? = null,
    builtIn: Map<String, String> = emptyMap(), private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val defaults = builtIn.toMap()
    private val gate = Mutex()
    private data class Layers(
        val cached: Map<String, String> = emptyMap(), val remote: Map<String, String> = emptyMap(),
        val overrides: Map<String, String> = emptyMap(), val timestamp: Long? = null,
    )
    private val layers = MutableStateFlow(Layers())
    private val mutable = MutableStateFlow(defaults)
    public val lastRefreshMillis: Long? get() = layers.value.timestamp
    public val values: StateFlow<Map<String, String>> = mutable.asStateFlow()

    /** 只读取本地快照，已有远端值继续生效。 */
    public suspend fun load() {
        gate.withLock {
            val local = store?.read().orEmpty().toMap()
            publish { it.copy(cached = local) }
        }
    }

    /** 串行拉取，写入失败时不发布新值。 */
    public suspend fun refresh(): Outcome<Unit> = gate.withLock {
        try {
            val data = source.load().toMap()
            val timestamp = nowMillis()
            store?.write(data.toMap())
            publish { it.copy(remote = data, timestamp = timestamp) }
            Outcome.Value(Unit)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Outcome.Failure(DuskFailure("开关刷新失败", "flags_refresh_failed"))
        }
    }

    /** 空值撤销覆盖，恢复下层值。 */
    public fun override(key: String, value: String?) {
        require(key.isNotBlank())
        publish { it.copy(overrides = if (value == null) it.overrides - key else it.overrides + (key to value)) }
    }

    private inline fun publish(change: (Layers) -> Layers) {
        layers.update(change)
        mutable.update {
            val snapshot = layers.value
            defaults + snapshot.cached + snapshot.remote + snapshot.overrides
        }
    }

    /** 只解析明确的布尔值。 */
    public fun boolean(key: String, default: Boolean): Boolean = string(key)?.toBooleanStrictOrNull() ?: default
    /** 读取合并后的值。 */
    public fun string(key: String): String? = values.value[key]
}
