/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:57"
 * @version 0.1.0-alpha01
 * @description 验证单次发布、类型化键和缓存版本保护。
 */
package io.github.asasa868.dusk.storage

import io.github.asasa868.dusk.storage.keyvalue.*
import io.github.asasa868.dusk.state.offline.OfflineValue
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.builtins.serializer
import kotlin.test.*

class StoreTest {
    @Test fun atomicSnapshot() = runTest {
        val store = MemoryObservableStore()
        val key = KeyValueKey("n", JsonCodec(Int.serializer()))
        val changes = async(start = CoroutineStart.UNDISPATCHED) { store.observe("n").take(2).toList() }
        store.writeAll(mapOf("n" to "1", "s" to "a"))
        assertEquals(listOf(null, "1"), changes.await())
        assertEquals(1, store.read(key))
        assertFails { store.writeAll(mapOf("s" to "b", "" to "invalid")) }
        assertEquals("a", store.get("s"))
        store.write(key, 2)
        assertEquals(2, store.read(key))
        store.remove(key)
        assertNull(store.read(key))
        store.close()
        assertFails { store.get("s") }
    }
    @Test fun lastValidCache() = runTest {
        val store = MemoryObservableStore()
        val flags = KeyValueStoreFeatureFlagStore(store)
        flags.write(mapOf("dark" to "yes"))
        assertEquals("yes", KeyValueStoreFeatureFlagStore(store).read()?.get("dark"))
        val cache = StoreCache(store, JsonCodec(String.serializer()))
        val old = OfflineValue("value:ok", 15)
        cache.write(old)
        store.put("offline.v1", "2:17:x")
        assertEquals(old, cache.read())
        assertNull(StoreCache(store, JsonCodec(String.serializer())).read())
        store.close()
    }
}
