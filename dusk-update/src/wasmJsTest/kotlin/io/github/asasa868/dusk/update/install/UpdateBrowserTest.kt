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

class UpdateBrowserTest {
    @Test fun refreshOnly() = runTest {
        val info = DuskUpdateInfo("web", 2, "url", 0, "a".repeat(64))
        val updater = DuskUpdate(BrowserUpdate).updater { info }
        assertEquals(Outcome.Value(UpdateState.REFRESH_REQUIRED), BrowserUpdateHost(updater) { error("未就绪") }.apply(info))
    }
}
