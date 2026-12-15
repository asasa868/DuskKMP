/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 按地址、分段范围与请求头隔离本地文件，按最近使用时间淘汰。
 */
package io.github.asasa868.dusk.media.player

import java.io.File
import java.net.*
import java.security.MessageDigest
import java.nio.file.*
import uk.co.caprica.vlcj.media.callback.seekable.SeekableCallbackMedia

internal class Segments(private val dir: File, private val limit: Long) {
    fun read(item: DuskMediaItem, range: String = ""): ByteArray {
        val parts = listOf(item.url, range) + item.headers.toSortedMap().flatMap { listOf(it.key, it.value) }
        val key = MessageDigest.getInstance("SHA-256").digest(parts.joinToString(0.toChar().toString()).toByteArray())
            .joinToString("") { "%02x".format(it) }
        val file = File(dir, key)
        if (limit > 0 && file.isFile) {
            file.setLastModified(System.currentTimeMillis())
            return file.readBytes()
        }
        val http = URI(item.url).toURL().openConnection() as HttpURLConnection
        val bytes = try {
            http.connectTimeout = 8000
            http.readTimeout = 15000
            http.instanceFollowRedirects = false
            item.headers.forEach { (k, v) -> http.setRequestProperty(k, v) }
            if (range.isNotEmpty()) http.setRequestProperty("Range", range)
            if (http.responseCode !in 200..299) throw DuskMediaException(DuskMediaError.NETWORK)
            http.inputStream.use { it.readBytes() }
        } finally { http.disconnect() }
        if (bytes.size.toLong() in 1..limit) synchronized(Segments::class.java) {
            dir.mkdirs()
            val tmp = File.createTempFile("segment", ".part", dir)
            try {
                tmp.writeBytes(bytes)
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally { tmp.delete() }
            var total = 0L
            dir.listFiles()?.filter { it.name.matches(Regex("[0-9a-f]{64}")) }
                ?.sortedByDescending { it.lastModified() }?.forEach { total += it.length(); if (total > limit) it.delete() }
        }
        return bytes
    }
}

/** 原生回调只持有当前区块，跳播后按目标偏移读取。 */
internal class SegmentInput(private val segments: Segments, private val item: DuskMediaItem) : SeekableCallbackMedia() {
    private var offset = 0L
    private var start = -1L
    private var chunk = ByteArray(0)
    private var length = -1L
    override fun onGetSize(): Long = length
    override fun onOpen(): Boolean {
        val http = URI(item.url).toURL().openConnection() as HttpURLConnection
        try {
            http.requestMethod = "HEAD"
            http.instanceFollowRedirects = false
            http.connectTimeout = 8000
            http.readTimeout = 8000
            item.headers.forEach { (k, v) -> http.setRequestProperty(k, v) }
            length = http.contentLengthLong
            offset = 0
            return length > 0 && http.responseCode == 200
        } finally { http.disconnect() }
    }
    override fun onRead(buffer: ByteArray, size: Int): Int {
        if (offset >= length) return 0
        if (offset !in start until start + chunk.size) {
            start = offset / 524288 * 524288
            chunk = segments.read(item, "bytes=$start-" + minOf(start + 524287, length - 1))
            if (chunk.size.toLong() == length) start = 0
        }
        val pos = (offset - start).toInt()
        val count = minOf(size, chunk.size - pos)
        if (count <= 0) return -1
        chunk.copyInto(buffer, 0, pos, pos + count)
        offset += count
        return count
    }
    override fun onSeek(position: Long): Boolean {
        if (position !in 0..length) return false
        offset = position
        return true
    }
    override fun onClose() { chunk = ByteArray(0) }
}
