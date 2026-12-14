/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 更新包与网络缓存分别保存在独立私有目录。
 */
package io.github.asasa868.dusk.update.source

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import android.content.Context
import okhttp3.*
import java.io.File

public class DuskOkHttpUpdateDownloader(context: Context) : DuskUpdateDownloader, DuskResource {
    private val root = context.cacheDir.canonicalFile.resolve("update")
    private val access = AndroidFileAccess("update", context.contentResolver)
    private val cache = Cache(context.cacheDir.resolve("update-http"), 32L * 1024 * 1024)
    private val client = OkHttpClient.Builder().cache(cache).build()
    override suspend fun download(info: DuskUpdateInfo): Outcome<FileRef> = withContext(Dispatchers.IO) {
        require(info.platform == "android" && root.canonicalFile == root)
        check(root.isDirectory || root.mkdirs())
        val call = client.newCall(Request.Builder().url(info.url).build())
        call.execute().use { response ->
            check(response.code == 200)
            val file = File.createTempFile("package-", ".apk", root)
            try {
                response.body.byteStream().use { input -> file.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var count = 0L
                    while (true) {
                        ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        count += size
                        check(count <= info.length)
                        output.write(buffer, 0, size)
                    }
                    check(count == info.length)
                } }
                Outcome.Value(access.directory(file))
            } catch (error: Throwable) { file.delete(); throw error }
        }
    }
    override suspend fun close() { cache.close(); client.connectionPool.evictAll(); client.dispatcher.executorService.shutdown() }
}
