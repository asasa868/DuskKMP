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

class UpdateDesktopTest {
    @Test fun signatureRequired() = runTest {
        val file = java.io.File.createTempFile("package", ".pkg")
        try {
            file.writeText("abc")
            val info = DuskUpdateInfo(desktopPlatform, 2, "url", 3, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
            val ref = DesktopFileAccess("test").selected(file)
            val updater = DuskUpdate({ Outcome.Value(ref) }).updater { info }
            assertIs<Outcome.Unsupported>(updater.verify(ref, info))
            var opened = false
            val host = DesktopUpdateHost(updater, 1, { _, _ -> false }) { opened = true }
            assertIs<Outcome.Failure>(host.apply(info))
            assertIs<Outcome.Failure>(host.apply(info.copy(versionCode = 1)))
            assertFalse(opened)
            assertNotNull(updater.downloadedAtMillis)
        } finally { file.delete() }
    }
}
