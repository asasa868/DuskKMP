/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:50"
 * @version 0.1.0-alpha01
 * @description 按块传输已授权文件，区分传输失败、平台限制和取消。
 */
package io.github.asasa868.dusk.network.transfer

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import io.github.asasa868.dusk.network.http.*
import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException

public data class Progress(val transferred: Long, val total: Long?)

/** 平台层只负责句柄读写，调用方负责提供临时目标。 */
public interface TransferFiles {
    public val uploadProgressAvailable: Boolean
    public suspend fun read(file: FileRef, consume: suspend (ByteArray) -> Unit)
    public suspend fun write(file: FileRef, next: suspend () -> ByteArray?)
}

public class DuskFileTransfer(
    private val client: HttpClient, private val access: FileAccess, private val files: TransferFiles,
    private val uploadProgress: (Progress) -> Unit = {},
) {
    public suspend fun download(url: String, target: FileRef, progress: (Progress) -> Unit): Outcome<Long> = try {
        access.requireOwned(target)
        client.prepareGet(url).execute { response ->
            if (response.status != HttpStatusCode.OK) return@execute Outcome.Failure(
                DuskFailure("下载拒绝", "http_" + response.status.value, FailureCategory.HTTP),
            )
            val total = response.contentLength()?.takeIf { response.headers[HttpHeaders.ContentEncoding] == null }
            val input = response.bodyAsChannel()
            var count = 0L
            val buffer = ByteArray(65536)
            files.write(target) {
                currentCoroutineContext().ensureActive()
                val length = input.readAvailable(buffer)
                if (length == -1) {
                    check(total == null || count == total)
                    null
                } else {
                    count += length
                    progress(Progress(count, total))
                    buffer.copyOf(length)
                }
            }
            Outcome.Value(count)
        }
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        Outcome.Failure(DuskFailure("下载失败", "download_failed"))
    }

    public suspend fun upload(file: FileRef, req: Request): HttpResult<Unit> = try {
        require(req.body == null && req.method != HttpMethod.Get && req.method != HttpMethod.Head)
        val size = access.stat(file).sizeBytes
        val response = client.request(req.path) {
            applyRequest(req)
            setBody(object : OutgoingContent.WriteChannelContent() {
                override val contentLength: Long? = size
                override suspend fun writeTo(channel: ByteWriteChannel) {
                    var count = 0L
                    files.read(file) {
                        channel.writeFully(it)
                        count += it.size
                        if (files.uploadProgressAvailable) uploadProgress(Progress(count, size))
                    }
                    check(size == null || size == count)
                }
            })
        }
        if (response.status.isSuccess()) HttpResult.Success(Unit)
        else HttpResult.NetworkFailure(DuskFailure("上传拒绝", "http_" + response.status.value, FailureCategory.HTTP))
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        HttpResult.NetworkFailure(DuskFailure("上传失败", "upload_failed", FailureCategory.TRANSPORT))
    }
}
