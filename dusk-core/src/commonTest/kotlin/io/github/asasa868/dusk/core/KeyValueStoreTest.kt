package io.github.asasa868.dusk.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** 存储契约验证；测试密码器只是可观测替身，不是可用加密算法。 */
class KeyValueStoreTest {
    @Test
    fun memoryStoreIsIsolatedSerializesConcurrentWritesAndRejectsClosedCalls() = runTest {
        val first = MemoryKeyValueStore()
        val second = MemoryKeyValueStore()
        (1..100).map { index -> async { first.put("key-" + index, index.toString()) } }.awaitAll()
        repeat(100) { assertEquals((it + 1).toString(), first.get("key-" + (it + 1))) }
        assertNull(second.get("key-1"))
        first.remove("key-1")
        assertNull(first.get("key-1"))
        assertFailsWith<IllegalArgumentException> { first.put(" ", "value") }
        first.clear()
        assertNull(first.get("key-2"))
        first.close(); first.close()
        assertFailsWith<DuskLifecycleException> { first.get("key-2") }
        second.close()
    }

    @Test
    fun encryptedDecoratorWritesOnlyCiphertextAndBindsTheStorageKey() = runTest {
        val backing = MemoryKeyValueStore()
        val cipher = object : KeyValueCipher {
            override suspend fun encrypt(key: String, plaintext: String): String = key + ":" + plaintext.reversed()
            override suspend fun decrypt(key: String, ciphertext: String): String {
                require(ciphertext.startsWith(key + ":"))
                return ciphertext.removePrefix(key + ":").reversed()
            }
        }
        val store = EncryptedKeyValueStore(backing, cipher)
        store.put("session", "private-value")
        assertEquals("dusk:session:eulav-etavirp", backing.get("dusk:session"))
        assertEquals("private-value", store.get("session"))
        backing.put("dusk:other", backing.get("dusk:session")!!)
        assertFailsWith<IllegalArgumentException> { store.get("other") }
        store.close()
        assertEquals("dusk:session:eulav-etavirp", backing.get("dusk:session"))
        assertFailsWith<DuskLifecycleException> { store.clear() }
        backing.close()
    }

    @Test
    fun encryptionFailureDoesNotWritePlaintextAndOwnedBackendCloses() = runTest {
        val backing = MemoryKeyValueStore()
        val cipher = object : KeyValueCipher {
            override suspend fun encrypt(key: String, plaintext: String): String = error("加密失败")
            override suspend fun decrypt(key: String, ciphertext: String): String = error("认证失败")
        }
        val store = EncryptedKeyValueStore(backing, cipher, ResourceOwnership.OWNED)
        assertFailsWith<IllegalStateException> { store.put("session", "private-value") }
        assertNull(backing.get("dusk:session"))
        backing.put("dusk:session", "malformed")
        assertFailsWith<IllegalStateException> { store.get("session") }
        store.close()
        assertFailsWith<DuskLifecycleException> { backing.get("session") }
    }

    @Test
    fun borrowedEncryptedStoreClearRemovesTrackedKeysAndPreservesOtherDelegateData() = runTest {
        val backing = MemoryKeyValueStore()
        val cipher = object : KeyValueCipher {
            override suspend fun encrypt(key: String, plaintext: String): String = key + "|" + plaintext.reversed()
            override suspend fun decrypt(key: String, ciphertext: String): String {
                require(ciphertext.startsWith(key + "|"))
                return ciphertext.substringAfter('|').reversed()
            }
        }
        backing.put("profile:existing", "profile:existing|gnitsixe")
        backing.put("other:preserved", "raw")
        val store = EncryptedKeyValueStore(backing, cipher, namespace = "profile")

        assertEquals("existing", store.get("existing"))
        store.put("new", "value")
        store.clear()

        assertNull(backing.get("profile:existing"))
        assertNull(backing.get("profile:new"))
        assertEquals("raw", backing.get("other:preserved"))
        store.close()
        assertEquals("raw", backing.get("other:preserved"))
        backing.close()
    }

    @Test
    fun namespaceAndKeysRejectColonSeparators() = runTest {
        val backing = MemoryKeyValueStore()
        val cipher = object : KeyValueCipher {
            override suspend fun encrypt(key: String, plaintext: String): String = key + "|" + plaintext
            override suspend fun decrypt(key: String, ciphertext: String): String = ciphertext.substringAfter('|')
        }

        assertFailsWith<IllegalArgumentException> { EncryptedKeyValueStore(backing, cipher, namespace = "a:b") }
        val store = EncryptedKeyValueStore(backing, cipher, namespace = "safe")
        assertFailsWith<IllegalArgumentException> { store.put("a:b", "value") }
        store.close()
        backing.close()
    }

    @Test
    fun encryptedRemoveIsNamespacedAndIdempotent() = runTest {
        val backing = MemoryKeyValueStore()
        val cipher = object : KeyValueCipher {
            override suspend fun encrypt(key: String, plaintext: String): String = key + "|" + plaintext
            override suspend fun decrypt(key: String, ciphertext: String): String {
                require(ciphertext.startsWith(key + "|"))
                return ciphertext.substringAfter('|')
            }
        }
        val store = EncryptedKeyValueStore(backing, cipher, namespace = "account")
        backing.put("token", "outside")
        store.put("token", "inside")

        store.remove("token")
        store.remove("token")

        assertNull(backing.get("account:token"))
        assertEquals("outside", backing.get("token"))
        store.close()
        backing.close()
    }
}

