/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:55"
 * @version 0.1.0-alpha01
 * @description 版本检查失败时保留最后成功读取或写入的快照。
 */
package io.github.asasa868.dusk.storage.keyvalue

import io.github.asasa868.dusk.core.KeyValueStore
import io.github.asasa868.dusk.state.flags.FeatureFlagStore
import io.github.asasa868.dusk.state.offline.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.builtins.*

public class StoreCache<T>(
    private val store: KeyValueStore, private val codec: Codec<T>, private val key: String = "offline.v1",
) : OfflineCache<T> {
    private val gate = Mutex()
    private var last: OfflineValue<T>? = null
    override suspend fun read(): OfflineValue<T>? = gate.withLock {
        val raw = store.get(key) ?: return@withLock null.also { last = null }
        val parts = raw.split(':', limit = 3)
        if (parts.size != 3 || parts[0] != "1") return@withLock last
        val stamp = parts[1].toLongOrNull() ?: return@withLock last
        try { OfflineValue(codec.decode(parts[2]), stamp).also { last = it } }
        catch (_: IllegalArgumentException) { last }
    }
    override suspend fun write(value: OfflineValue<T>) {
        gate.withLock {
            store.put(key, "1:" + value.updatedAtMillis + ":" + codec.encode(value.data))
            last = value
        }
    }
}

public class KeyValueStoreFeatureFlagStore(store: KeyValueStore) : FeatureFlagStore {
    private val cache = StoreCache(store, JsonCodec(MapSerializer(String.serializer(), String.serializer())), "flags.v1")
    override suspend fun read(): Map<String, String>? = cache.read()?.data?.toMap()
    override suspend fun write(values: Map<String, String>): Unit = cache.write(OfflineValue(values.toMap(), 0))
}
