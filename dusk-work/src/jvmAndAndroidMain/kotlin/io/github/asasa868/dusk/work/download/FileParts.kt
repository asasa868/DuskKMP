/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 在同一目录暂存文件并按分片身份恢复下载。
 */
package io.github.asasa868.dusk.work.download

import io.github.asasa868.dusk.core.file.FileRef
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json

public class FileParts(directory: File, private val grant: (File) -> FileRef) : DownloadParts {
    private val root = directory.canonicalFile.also { check(it.isDirectory || it.mkdirs()) }
    private fun part(req: DuskDownloadRequest, suffix: String = ".part"): File {
        val tag = MessageDigest.getInstance("SHA-256").digest(Json.encodeToString(req).encodeToByteArray()).toHexString()
        return root.resolve(tag + suffix).also { check(it.canonicalFile == it) }
    }
    override suspend fun offset(req: DuskDownloadRequest): Long = withContext(Dispatchers.IO) { part(req).length() }
    override suspend fun reset(req: DuskDownloadRequest): Unit = withContext(Dispatchers.IO) { part(req).writeBytes(byteArrayOf()) }
    override suspend fun append(req: DuskDownloadRequest, bytes: ByteArray): Unit = withContext(Dispatchers.IO) { part(req).appendBytes(bytes) }
    override suspend fun digest(req: DuskDownloadRequest): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        part(req).inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        digest.digest().toHexString()
    }
    override suspend fun deliver(req: DuskDownloadRequest): FileRef = withContext(Dispatchers.IO) {
        val output = part(req, ".download")
        check(part(req).renameTo(output))
        grant(output)
    }
}
