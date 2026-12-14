package io.github.asasa868.dusk.core.file

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 只接受调用方明确选定的路径，拒绝符号链接改向。 */
public class DesktopFileAccess(owner: String) : FileAccess(owner) {
    /** 固定选择时的规范路径。 */
    public fun selected(file: File, expiresAtMillis: Long? = null): FileRef = grant(file.canonicalFile, expiresAtMillis)

    private fun verified(handle: Any): File = (handle as File).also { check(it.canonicalFile == it) }
    override suspend fun metadata(handle: Any): FileInfo = withContext(Dispatchers.IO) {
        val file = verified(handle)
        FileInfo(file.name, Files.size(file.toPath()), Files.probeContentType(file.toPath()))
    }
    override suspend fun transfer(from: Any, to: Any): Long = withContext(Dispatchers.IO) {
        val source = verified(from)
        val target = verified(to)
        require(!target.exists() || !Files.isSameFile(source.toPath(), target.toPath()))
        source.inputStream().use { input -> target.outputStream().use { input.transferChunks(it) } }
    }
}
