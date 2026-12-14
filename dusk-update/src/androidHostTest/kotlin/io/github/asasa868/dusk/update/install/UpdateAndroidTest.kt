/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 核对平台行为、边界和拒绝原因。
 */
package io.github.asasa868.dusk.update.install

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.update.source.*
import io.github.asasa868.dusk.update.DuskUpdate
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class UpdateAndroidTest {
    @Test fun alteredBytes() {
        val file = java.io.File.createTempFile("package", ".apk").canonicalFile
        try {
            file.writeText("abc")
            val info = DuskUpdateInfo("android", 1, "url", 3, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
            verifyBytes(file, info)
            file.writeText("xyz")
            assertFailsWith<DuskUpdateException> { verifyBytes(file, info) }
            assertFailsWith<DuskUpdateException> { verifyBytes(file, info.copy(length = 2)) }
        } finally { file.delete() }
    }
}
