/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 核对平台行为、边界和拒绝原因。
 */
package io.github.asasa868.dusk.work.runtime

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.work.operation.*
import io.github.asasa868.dusk.work.download.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import io.github.asasa868.dusk.work.notification.*
import io.github.asasa868.dusk.network.transfer.Progress
import io.github.asasa868.dusk.storage.keyvalue.MemoryObservableStore
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class WorkBrowserTest {
    @Test fun resumeBlob() = runTest {
        val req = DuskDownloadRequest("http://127.0.0.1:18891/fixture/file/m6", 262144,
            "2312394bd99545d9de131c24efb781e765ac1aec243f2ed9347597a793a415e9", "\"fixture-v1\"")
        val parts = BrowserParts(BrowserFileAccess("work"))
        parts.reset(req)
        parts.append(req, byteArrayOf(1, 2))
        assertEquals(2L, parts.offset(req))
        assertEquals(64, parts.digest(req).length)
        parts.reset(req)
        val progress = DuskWorkNotifications()
        assertIs<Outcome.Value<*>>(progress.show("task", Progress(2, 4)))
        progress.cancel("task")
    }
}
