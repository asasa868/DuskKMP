/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 按块计算包摘要并验证实际长度。
 */
package io.github.asasa868.dusk.update.install

import io.github.asasa868.dusk.update.source.DuskUpdateInfo
import java.io.File
import java.security.MessageDigest

internal fun verifyBytes(file: File, info: DuskUpdateInfo) {
    if (!file.isFile || file.canonicalFile != file || file.length() != info.length) throw DuskUpdateException("invalid_length")
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    if (!digest.digest().toHexString().equals(info.sha256, true)) throw DuskUpdateException("invalid_digest")
}
