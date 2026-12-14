package io.github.asasa868.dusk.core.file

import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal suspend fun InputStream.transferChunks(output: OutputStream): Long {
    val buffer = ByteArray(65536)
    var size = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = read(buffer)
        if (count < 0) return size
        output.write(buffer, 0, count)
        size += count
    }
}
