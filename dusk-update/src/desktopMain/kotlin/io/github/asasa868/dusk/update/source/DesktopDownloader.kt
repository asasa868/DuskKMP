/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 通过文件传输接口下载匹配当前系统的包。
 */
package io.github.asasa868.dusk.update.source

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.network.transfer.*
import io.ktor.client.HttpClient
import java.io.File

public val desktopPlatform: String get() = when {
    System.getProperty("os.name").startsWith("Mac") -> "macos"
    System.getProperty("os.name").startsWith("Windows") -> "windows"
    else -> "linux"
}
public class DesktopDownloader(client: HttpClient, private val directory: File) : DuskUpdateDownloader {
    private val access = DesktopFileAccess("update")
    private val transfer = DuskFileTransfer(client, access, DesktopFiles())
    override suspend fun download(info: DuskUpdateInfo): Outcome<FileRef> = withContext(Dispatchers.IO) {
        require(info.platform == desktopPlatform)
        check(directory.isDirectory || directory.mkdirs())
        val extension = when (desktopPlatform) { "windows" -> ".msi"; "macos" -> ".pkg"; else -> ".deb" }
        val file = File.createTempFile("update-", extension, directory)
        val ref = access.selected(file)
        try {
            val result = transfer.download(info.url, ref) { check(it.transferred <= info.length) }
            check(result is Outcome.Value && result.value == info.length)
            Outcome.Value(ref)
        } catch (error: Throwable) { file.delete(); throw error }
    }
}
