/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:53"
 * @version 0.1.0-alpha01
 * @description 类型化键、原子快照及独立错误通道。
 */
package io.github.asasa868.dusk.storage.keyvalue

import io.github.asasa868.dusk.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

public interface Codec<T> {
    public fun encode(value: T): String
    public fun decode(value: String): T
}
public class JsonCodec<T>(private val serializer: KSerializer<T>) : Codec<T> {
    override fun encode(value: T): String = Json.encodeToString(serializer, value)
    override fun decode(value: String): T = Json.decodeFromString(serializer, value)
}
public class KeyValueKey<T>(public val name: String, public val codec: Codec<T>) {
    init { require(name.isNotBlank()) }
}
public suspend fun <T> KeyValueStore.read(key: KeyValueKey<T>): T? = get(key.name)?.let(key.codec::decode)
public suspend fun <T> KeyValueStore.write(key: KeyValueKey<T>, value: T): Unit = put(key.name, key.codec.encode(value))
public suspend fun <T> KeyValueStore.remove(key: KeyValueKey<T>): Unit = remove(key.name)

public interface ObservableStore : KeyValueStore {
    public val errors: Flow<DuskFailure>
    public fun observe(key: String): Flow<String?>
    public suspend fun writeAll(values: Map<String, String>)
}

internal interface Backend : DuskResource {
    suspend fun load(): Map<String, String>
    suspend fun save(values: Map<String, String>)
}

internal class SnapshotStore(private val backend: Backend?, initial: Map<String, String>) : ObservableStore {
    private val gate = Mutex()
    private val state = MutableStateFlow<Map<String, String>?>(initial.toMap())
    private val failures = MutableSharedFlow<DuskFailure>(extraBufferCapacity = 8)
    override val errors: Flow<DuskFailure> = failures.asSharedFlow()
    private fun snapshot() = checkNotNull(state.value) { "仓已关闭" }
    override fun observe(key: String): Flow<String?> {
        require(key.isNotBlank())
        snapshot()
        return state.takeWhile { it != null }.map { it?.get(key) }.distinctUntilChanged()
    }
    override suspend fun get(key: String): String? {
        require(key.isNotBlank())
        return snapshot()[key]
    }
    internal fun currentSnapshot(): Map<String, String>? = state.value?.toMap()
    private suspend fun change(transform: (Map<String, String>) -> Map<String, String>) = gate.withLock {
        val next = transform(snapshot())
        currentCoroutineContext().ensureActive()
        try {
            withContext(NonCancellable) {
                backend?.save(next)
                state.value = next
            }
        } catch (error: Exception) {
            if (error !is CancellationException) failures.tryEmit(DuskFailure("写入失败", "store_write_failed"))
            throw error
        }
    }
    override suspend fun writeAll(values: Map<String, String>) {
        val copy = values.toMap()
        require(copy.keys.none { it.isBlank() })
        change { it + copy }
    }
    override suspend fun put(key: String, value: String): Unit = writeAll(mapOf(key to value))
    override suspend fun remove(key: String) { require(key.isNotBlank()); change { it - key } }
    override suspend fun clear(): Unit = change { emptyMap() }
    override suspend fun close() {
        gate.withLock {
            if (state.value != null) { state.value = null; backend?.close() }
        }
    }
}

public class MemoryObservableStore : ObservableStore by SnapshotStore(null, emptyMap())
