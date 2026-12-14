/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:57"
 * @version 0.1.0-alpha01
 * @description 验证共享租约、密文认证和末次关闭后的持久性。
 */
package io.github.asasa868.dusk.storage

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.storage.crypto.*
import io.github.asasa868.dusk.storage.plugin.*
import kotlinx.coroutines.*
import kotlin.test.*

internal suspend fun persistence(location: StorageLocation, keys: KeyProvider) = coroutineScope {
    val runtime = StorageRuntime(location)
    val other = StorageRuntime(location)
    val store = runtime.store("test")
    val leases = List(10) { async { other.store("test") } }.awaitAll()
    store.put("test", "value")
    leases.forEach { assertEquals("value", it.get("test")); it.close() }
    other.close()
    assertEquals("value", store.get("test"))
    val secure = (SecureStores(runtime).open("test", keys) as Outcome.Value).value
    secure.put("a", "plaintext")
    val raw = runtime.store("secure_v1_test")
    val encrypted = checkNotNull(raw.get("a"))
    assertFalse(encrypted.contains("plaintext"))
    raw.put("b", encrypted)
    assertFails { secure.get("b") }
    raw.put("a", encrypted.dropLast(5))
    assertFails { secure.get("a") }
    secure.put("a", "sealed")
    runtime.close()
    assertFails { store.get("test") }
    val reopened = StorageRuntime(location)
    try {
        assertEquals("value", reopened.store("test").get("test"))
        assertEquals("sealed", (SecureStores(reopened).open("test", keys) as Outcome.Value).value.get("a"))
    } finally { reopened.close() }
}
