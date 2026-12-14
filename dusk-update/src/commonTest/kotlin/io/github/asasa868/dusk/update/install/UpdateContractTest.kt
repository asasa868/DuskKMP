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

class UpdateContractTest {
    @Test fun discovery() = runTest {
        val info = DuskUpdateInfo("web", 2, "url", 1, "a".repeat(64))
        val updater = DuskUpdate({ unsupported() }).updater { info }
        assertEquals(Outcome.Value(info), updater.check())
        assertNotNull(updater.checkedAtMillis)
        assertIs<Outcome.Unsupported>(updater.download(info))
        assertNull(updater.downloadedAtMillis)
    }
    @Test fun verification() {
        assertFails { DuskUpdateInfo("android", 2, "url", 1, "bad") }
        assertEquals("update.install", unsupported().capability)
    }
    @Test fun consent() {
        assertEquals(unsupported(), unsupported().then { error("未授权") })
        assertFalse(UpdateState.entries.any { it.name == "INSTALLED" })
    }
}
