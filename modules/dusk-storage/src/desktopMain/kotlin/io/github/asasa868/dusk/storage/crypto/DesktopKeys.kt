/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:55"
 * @version 0.1.0-alpha01
 * @description 委托宿主系统钥匙串保管密钥集，缺少安全后端时拒绝打开。
 */
package io.github.asasa868.dusk.storage.crypto

import com.google.crypto.tink.*
import com.google.crypto.tink.aead.*
import io.github.asasa868.dusk.core.KeyValueCipher
import kotlinx.coroutines.*

/** 钥匙串必须原子读取或创建条目，禁止将密钥写到普通文件。 */
public fun interface SystemKeychain {
    public fun loadOrCreate(alias: String, create: () -> ByteArray): ByteArray
}
public class DesktopKeys(private val keychain: SystemKeychain) : KeyProvider {
    override suspend fun cipher(name: String): KeyValueCipher = withContext(Dispatchers.IO) {
        AeadConfig.register()
        val access = InsecureSecretKeyAccess.get()
        val bytes = keychain.loadOrCreate("dusk.v1.$name") {
            TinkProtoKeysetFormat.serializeKeyset(KeysetHandle.generateNew(PredefinedAeadParameters.AES256_GCM), access)
        }
        try {
            val keys = TinkProtoKeysetFormat.parseKeyset(bytes, access)
            TinkCipher(keys.getPrimitive(RegistryConfiguration.get(), Aead::class.java))
        } finally { bytes.fill(0) }
    }
}
