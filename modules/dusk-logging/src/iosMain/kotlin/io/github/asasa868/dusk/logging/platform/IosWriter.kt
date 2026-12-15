@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.logging.file

import io.github.asasa868.dusk.core.file.FileRef
import platform.Foundation.*

internal actual fun dailyWriter(directory: FileRef, failed: (String) -> Unit): DailyWriter = object : DailyWriter {
    private val lock = NSLock()
    private var closed = false
    private val fileName = Regex("dusk-[0-9]{4}-[0-9]{2}-[0-9]{2}[.]log")
    override fun append(day: String, oldest: String, line: String) {
        val url = directory.requireHandle() as NSURL
        val acquired = url.startAccessingSecurityScopedResource()
        lock.lock()
        try {
            check(!closed)
            val dir = checkNotNull(url.path)
            val manager = NSFileManager.defaultManager
            if (!manager.fileExistsAtPath(dir)) check(manager.createDirectoryAtPath(dir, true, null, null))
            val path = "$dir/dusk-$day.log"
            if (!manager.fileExistsAtPath(path)) check(manager.createFileAtPath(path, null, null))
            val out = checkNotNull(NSFileHandle.fileHandleForWritingAtPath(path))
            try {
                out.seekToEndOfFile()
                out.writeData(checkNotNull(((line + "\n") as NSString).dataUsingEncoding(NSUTF8StringEncoding)))
            } finally { out.closeFile() }
            for (file in checkNotNull(manager.contentsOfDirectoryAtPath(dir, null)).filterIsInstance<String>()) {
                if (fileName.matches(file) && file < "dusk-$oldest.log") {
                    val old = "$dir/$file"
                    if (manager.attributesOfItemAtPath(old, null)?.get(NSFileType) == NSFileTypeRegular) check(manager.removeItemAtPath(old, null))
                }
            }
        } finally {
            lock.unlock()
            if (acquired) url.stopAccessingSecurityScopedResource()
        }
    }
    override suspend fun close() { lock.lock(); try { closed = true } finally { lock.unlock() } }
}
