/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:51"
 * @version 0.1.0-alpha01
 * @description 验证真实文件、完整性和进度终值。
 */
package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import io.github.asasa868.dusk.network.transfer.*
import io.github.asasa868.dusk.network.http.*
import io.ktor.http.*
import java.io.File
import kotlin.test.*

class TransferTest {
    @Test fun fileRoundTrip() = runNetworkTest {
        val client = createPlatformHttpClient()
        val access = DesktopFileAccess("test")
        val target = access.selected(File("build/transfer.bin"))
        val progress = mutableListOf<Progress>()
        val transfer = DuskFileTransfer(client, access, DesktopFiles()) { progress.add(it) }
        val base = "http://127.0.0.1:18891/fixture/"
        try {
            assertEquals(Outcome.Value(262144L), transfer.download(base + "file/test", target) { progress.add(it) })
            assertEquals(Progress(262144, 262144), progress.last())
            progress.clear()
            assertEquals(HttpResult.Success(Unit), transfer.upload(target, Request(base + "upload", HttpMethod.Post)))
            assertEquals(Progress(262144, 262144), progress.last())
            assertIs<Outcome.Failure>(transfer.download(base + "unknown", target) {})
        } finally { client.close() }
    }
}
