@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.core.file

import kotlinx.coroutines.*
import platform.Foundation.*
import platform.UniformTypeIdentifiers.UTType

/** 在系统授权范围内使用文件句柄，操作完成后归还访问权。 */
public class IosFileAccess(owner: String) : FileAccess(owner) {
    /** 登记选择器返回的本机文件或私有目录。 */
    public fun selected(url: NSURL, expiresAtMillis: Long? = null): FileRef {
        require(url.isFileURL())
        return grant(url, expiresAtMillis)
    }
    private inline fun <T> scoped(url: NSURL, action: (String) -> T): T {
        val acquired = url.startAccessingSecurityScopedResource()
        try { return action(checkNotNull(url.path)) } finally { if (acquired) url.stopAccessingSecurityScopedResource() }
    }
    override suspend fun metadata(handle: Any): FileInfo = withContext(Dispatchers.Default) {
        val url = handle as NSURL
        scoped(url) { path ->
            val attributes = checkNotNull(NSFileManager.defaultManager.attributesOfItemAtPath(path, null))
            val mime = url.pathExtension?.let { UTType.typeWithFilenameExtension(it)?.preferredMIMEType }
            FileInfo(url.lastPathComponent, (attributes[NSFileSize] as? NSNumber)?.longLongValue, mime)
        }
    }
    override suspend fun transfer(from: Any, to: Any): Long = withContext(Dispatchers.Default) {
        scoped(from as NSURL) { source -> scoped(to as NSURL) { target ->
            require(source != target)
            val input = checkNotNull(NSFileHandle.fileHandleForReadingAtPath(source))
            try {
                val manager = NSFileManager.defaultManager
                if (!manager.fileExistsAtPath(target)) check(manager.createFileAtPath(target, null, null))
                val output = checkNotNull(NSFileHandle.fileHandleForWritingAtPath(target))
                try {
                    output.truncateFileAtOffset(0uL)
                    var count = 0L
                    while (true) {
                        ensureActive()
                        val chunk = input.readDataOfLength(65536uL)
                        if (chunk.length == 0uL) break
                        output.writeData(chunk)
                        count += chunk.length.toLong()
                    }
                    count
                } finally { output.closeFile() }
            } finally { input.closeFile() }
        } }
    }
}
