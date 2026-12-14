/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:51"
 * @version 0.1.0-alpha01
 * @description 在浏览器私有文件系统中验证双向传输。
 */
package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import io.github.asasa868.dusk.network.transfer.*
import io.github.asasa868.dusk.network.http.*
import io.ktor.http.*
import kotlin.js.JsAny
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.*

private fun open(ready: (JsAny) -> Unit, fail: () -> Unit): Unit = js("navigator.storage.getDirectory().then(d=>d.getFileHandle('m2.bin',{create:true})).then(ready,fail)")
private fun remove(): Unit = js("navigator.storage.getDirectory().then(d=>d.removeEntry('m2.bin'))")

class BrowserTransferTest {
    @Test fun browserFile() = runNetworkTest {
        val handle = CompletableDeferred<JsAny>()
        open({ handle.complete(it) }, { handle.completeExceptionally(IllegalStateException()) })
        val access = BrowserFileAccess("browser")
        val file = access.selected(handle.await())
        val client = createPlatformHttpClient()
        val transfer = DuskFileTransfer(client, access, BrowserFiles(access)) { fail("网页不应报告上传进度") }
        val base = "http://127.0.0.1:18891/fixture/"
        try {
            assertEquals(Outcome.Value(262144L), transfer.download(base + "file/test", file) {})
            assertEquals(HttpResult.Success(Unit), transfer.upload(file, Request(base + "upload", HttpMethod.Post)))
        } finally { client.close(); remove() }
    }
}
