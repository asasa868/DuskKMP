/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:55"
 * @version 0.1.0-alpha01
 * @description 用认证加密原语保护存储值，密钥由宿主或系统管理。
 */
package io.github.asasa868.dusk.storage.crypto

import com.google.crypto.tink.Aead
import io.github.asasa868.dusk.core.KeyValueCipher
import kotlin.io.encoding.Base64
import kotlinx.coroutines.*

internal class TinkCipher(private val aead: Aead) : KeyValueCipher {
    override suspend fun encrypt(key: String, plaintext: String): String = withContext(Dispatchers.IO) {
        Base64.encode(aead.encrypt(plaintext.encodeToByteArray(), key.encodeToByteArray()))
    }
    override suspend fun decrypt(key: String, ciphertext: String): String = withContext(Dispatchers.IO) {
        aead.decrypt(Base64.decode(ciphertext), key.encodeToByteArray()).decodeToString(throwOnInvalidSequence = true)
    }
}
