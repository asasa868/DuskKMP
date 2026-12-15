/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 按强验证器绑定分片，交付之前校验长度和摘要。
 */
package io.github.asasa868.dusk.work.download

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.network.transfer.Progress
import io.ktor.client.HttpClient
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.utils.io.*
import kotlinx.serialization.Serializable
import kotlinx.coroutines.sync.*

@Serializable
public data class DuskDownloadRequest(
    val url: String, val length: Long, val sha256: String, val validator: String,
    val partId: String = sha256, val unmetered: Boolean = false,
) {
    init {
        require(url.isNotBlank() && length >= 0 && sha256.matches(Regex("[a-f0-9]{64}")))
        require(partId.matches(Regex("[a-zA-Z0-9_-]{1,96}")))
        require(validator.length >= 2 && validator.first() == '"' && validator.last() == '"' && validator.none { it.code < 32 })
    }
}
public interface DownloadParts {
    public suspend fun offset(req: DuskDownloadRequest): Long
    public suspend fun reset(req: DuskDownloadRequest)
    public suspend fun append(req: DuskDownloadRequest, bytes: ByteArray)
    public suspend fun digest(req: DuskDownloadRequest): String
    public suspend fun deliver(req: DuskDownloadRequest): FileRef
}
internal fun checkRange(code: Int, start: Long, req: DuskDownloadRequest, range: String?, etag: String?) {
    require(etag == req.validator)
    when (code) {
        200 -> Unit
        206 -> require(start < req.length && range == "bytes $start-${req.length - 1}/${req.length}")
        416 -> require(start == req.length && range == "bytes */${req.length}")
        else -> error("下载请求被拒绝")
    }
}
public class DuskDownloadEngine(private val client: HttpClient, private val parts: DownloadParts) {
    private val lock = Mutex()
    public suspend fun download(req: DuskDownloadRequest, progress: (Progress) -> Unit = {}): FileRef = lock.withLock {
        var count = parts.offset(req)
        if (count > req.length) { parts.reset(req); count = 0 }
        client.prepareGet(req.url) {
            if (count > 0) {
                header("Range", "bytes=$count-")
                header("If-Range", req.validator)
            }
        }.execute { response ->
            val code = response.status.value
            checkRange(code, count, req, response.headers["Content-Range"], response.headers["ETag"])
            if (code == 416) return@execute
            if (code == 200) { parts.reset(req); count = 0 }
            val input = response.bodyAsChannel()
            val buffer = ByteArray(32768)
            while (true) {
                currentCoroutineContext().ensureActive()
                val size = input.readAvailable(buffer)
                if (size < 0) break
                if (size == 0) continue
                check(count + size <= req.length)
                parts.append(req, buffer.copyOf(size))
                count += size
                progress(Progress(count, req.length))
            }
        }
        check(count == req.length && parts.offset(req) == req.length)
        if (parts.digest(req) != req.sha256) { parts.reset(req); error("下载摘要不符") }
        parts.deliver(req)
    }
}
public class DuskDownloadWorker(private val engine: DuskDownloadEngine) {
    public suspend fun run(request: DuskDownloadRequest, progress: (Progress) -> Unit = {}): FileRef = engine.download(request, progress)
}
