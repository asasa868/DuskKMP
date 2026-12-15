/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:55"
 * @version 0.1.0-alpha01
 * @description 只允许系统密钥库提供原语，已有别名失效时拒绝降级。
 */
package io.github.asasa868.dusk.storage.crypto

import com.google.crypto.tink.integration.android.AndroidKeystoreKmsClient
import io.github.asasa868.dusk.core.KeyValueCipher
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*

private val gate = Mutex()
public class AndroidKeys : KeyProvider {
    override suspend fun cipher(name: String): KeyValueCipher = withContext(Dispatchers.IO) {
        gate.withLock {
            TinkCipher(AndroidKeystoreKmsClient.getOrGenerateNewAeadKey("android-keystore://dusk.v1.$name"))
        }
    }
}
