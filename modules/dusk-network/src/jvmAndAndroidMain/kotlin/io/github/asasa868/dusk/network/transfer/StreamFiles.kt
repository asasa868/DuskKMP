/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:50"
 * @version 0.1.0-alpha01
 * @description 在读写调度器中处理文件流并确保异常关闭。
 */
package io.github.asasa868.dusk.network.transfer

import io.github.asasa868.dusk.core.file.FileRef
import java.io.*
import kotlinx.coroutines.*

public abstract class StreamFiles : TransferFiles {
    final override val uploadProgressAvailable: Boolean = true
    protected abstract fun input(file: FileRef): InputStream
    protected abstract fun output(file: FileRef): OutputStream

    final override suspend fun read(file: FileRef, consume: suspend (ByteArray) -> Unit): Unit = withContext(Dispatchers.IO) {
        input(file).use { stream ->
            val buffer = ByteArray(65536)
            while (true) {
                ensureActive()
                val size = stream.read(buffer)
                if (size < 0) break
                consume(buffer.copyOf(size))
            }
        }
    }
    override suspend fun write(file: FileRef, next: suspend () -> ByteArray?): Unit = withContext(Dispatchers.IO) {
        output(file).use { stream -> while (true) stream.write(next() ?: break) }
    }
}
