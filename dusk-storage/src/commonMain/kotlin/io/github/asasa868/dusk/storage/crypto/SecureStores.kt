/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:55"
 * @version 0.1.0-alpha01
 * @description 加密仓独占版本化命名空间，认证绑定仓名和键名。
 */
package io.github.asasa868.dusk.storage.crypto

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.storage.keyvalue.ObservableStore
import io.github.asasa868.dusk.storage.plugin.StorageRuntime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

public fun interface KeyProvider {
    public suspend fun cipher(name: String): KeyValueCipher
}

public class SecureStores(private val runtime: StorageRuntime) {
    public suspend fun open(name: String, keys: KeyProvider): Outcome<ObservableStore> {
        require(name.matches(Regex("[a-z0-9][a-z0-9_-]{0,75}")))
        return try {
            val cipher = keys.cipher(name)
            val store = runtime.store("secure_v1_$name")
            Outcome.Value(SecureStore(name, store, cipher))
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Outcome.Failure(DuskFailure("安全存储不可用", "secure_store_unavailable"))
        }
    }
}

private class SecureStore(val name: String, val raw: ObservableStore, val cipher: KeyValueCipher) : ObservableStore {
    private val failures = MutableSharedFlow<DuskFailure>(extraBufferCapacity = 8)
    override val errors: Flow<DuskFailure> = merge(raw.errors, failures)
    private suspend fun decrypt(key: String, text: String?): String? {
        if (text == null) return null
        return try {
            require(text.startsWith("1:"))
            cipher.decrypt("$name:$key", text.drop(2))
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            failures.tryEmit(DuskFailure("密文认证失败", "authentication_failed"))
            throw IllegalStateException("密文认证失败")
        }
    }
    override suspend fun get(key: String): String? = decrypt(key, raw.get(key))
    override fun observe(key: String): Flow<String?> = raw.observe(key).map { decrypt(key, it) }
    override suspend fun put(key: String, value: String): Unit = writeAll(mapOf(key to value))
    override suspend fun writeAll(values: Map<String, String>) {
        val sealed = values.toMap().mapValues { (key, value) -> "1:" + cipher.encrypt("$name:$key", value) }
        raw.writeAll(sealed)
    }
    override suspend fun remove(key: String): Unit = raw.remove(key)
    override suspend fun clear(): Unit = raw.clear()
    override suspend fun close(): Unit = raw.close()
}
