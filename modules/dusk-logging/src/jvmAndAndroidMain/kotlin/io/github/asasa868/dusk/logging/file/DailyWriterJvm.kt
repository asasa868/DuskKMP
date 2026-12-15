package io.github.asasa868.dusk.logging.file

import io.github.asasa868.dusk.core.file.FileRef
import java.io.File

internal actual fun dailyWriter(directory: FileRef, failed: (String) -> Unit): DailyWriter = object : DailyWriter {
    private val pattern = Regex("dusk-[0-9]{4}-[0-9]{2}-[0-9]{2}[.]log")
    private var last: String? = null
    @Volatile private var closed = false
    @Synchronized override fun append(day: String, oldest: String, line: String) {
        check(!closed)
        val dir = directory.requireHandle() as File
        check(dir.canonicalFile == dir && (dir.isDirectory || dir.mkdirs()))
        val file = File(dir, "dusk-$day.log")
        check(file.canonicalFile == file)
        file.appendText(line + "\n")
        if (last != day) {
            for (old in checkNotNull(dir.listFiles())) {
                if (old.isFile && pattern.matches(old.name) && old.name < "dusk-$oldest.log" && old.canonicalFile == old) {
                    check(old.delete() || !old.exists()) { "日志轮转失败" }
                }
            }
            last = day
        }
    }
    override suspend fun close() { closed = true }
}
