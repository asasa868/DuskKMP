/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:50"
 * @version 0.1.0-alpha01
 * @description 网页按块读取文件并写入授权文件系统，上传进度不可测。
 */
package io.github.asasa868.dusk.network.transfer

import io.github.asasa868.dusk.core.file.*
import kotlin.js.JsAny
import kotlin.coroutines.*
import kotlinx.coroutines.*
import kotlin.io.encoding.Base64

private fun blob(file: JsAny, offset: Double, done: (String) -> Unit, failed: () -> Unit): Unit = js("""
(async () => {
    try {
        const data = file.getFile ? await file.getFile() : file;
        const part = new Uint8Array(await data.slice(offset, offset + 16384).arrayBuffer());
        done(btoa(String.fromCharCode(...part)));
    } catch (_) { failed(); }
})()
""")
private fun writer(file: JsAny, done: (JsAny) -> Unit, failed: () -> Unit): Unit = js("file.createWritable().then(done, failed)")
private fun append(out: JsAny, part: String?, done: () -> Unit, failed: () -> Unit): Unit = js("""
(part === null ? out.close() : out.write(Uint8Array.from(atob(part), c => c.charCodeAt(0)))).then(done, failed)
""")
private fun abort(out: JsAny): Unit = js("out.abort().catch(() => {})")

public class BrowserFiles(private val access: BrowserFileAccess) : TransferFiles {
    override val uploadProgressAvailable: Boolean = false
    override suspend fun read(file: FileRef, consume: suspend (ByteArray) -> Unit) {
        val handle = access.browserHandle(file)
        var offset = 0.0
        while (true) {
            val part = suspendCancellableCoroutine<String> { cont ->
                blob(handle, offset, { cont.resume(it) }, { cont.resumeWithException(IllegalStateException("读取失败")) })
            }
            if (part.isEmpty()) break
            val bytes = Base64.decode(part)
            consume(bytes)
            offset += bytes.size
        }
    }
    override suspend fun write(file: FileRef, next: suspend () -> ByteArray?) {
        val handle = access.browserHandle(file)
        val out = suspendCoroutine<JsAny> { cont ->
            writer(handle, { cont.resume(it) }, { cont.resumeWithException(IllegalStateException("授权失败")) })
        }
        try {
            do {
                val part = next()?.let { Base64.encode(it) }
                suspendCancellableCoroutine<Unit> { cont ->
                    append(out, part, { cont.resume(Unit) }, { cont.resumeWithException(IllegalStateException("写入失败")) })
                }
            } while (part != null)
        } catch (error: Throwable) { abort(out); throw error }
    }
}
