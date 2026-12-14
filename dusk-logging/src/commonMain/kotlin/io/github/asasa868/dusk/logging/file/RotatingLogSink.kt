package io.github.asasa868.dusk.logging.file

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.FileRef
import io.github.asasa868.dusk.logging.*
import kotlinx.coroutines.flow.*
import kotlin.time.Duration.Companion.days

internal interface DailyWriter : DuskResource {
    fun append(day: String, oldest: String, line: String)
}
internal expect fun dailyWriter(directory: FileRef, failed: (String) -> Unit): DailyWriter

/** 以协调世界时分日，只轮转本输出端拥有的文件。网页异步失败通过状态流报告。 */
public class RotatingLogSink(directory: FileRef, private val keepDays: Int) : LogSink {
    init { require(keepDays in 1..36500) }
    private val error = MutableStateFlow<DuskFailure?>(null)
    public val lastError: StateFlow<DuskFailure?> = error.asStateFlow()
    private val writer = dailyWriter(directory) { error.value = DuskFailure("日志写入失败", it) }
    override fun emit(event: LogEvent) {
        val day = event.timestamp.toString().take(10)
        val oldest = (event.timestamp - (keepDays - 1).days).toString().take(10)
        try { writer.append(day, oldest, formatEvent(event)) } catch (failure: Exception) {
            error.value = DuskFailure("日志写入失败", "log_write_failed")
            throw failure
        }
    }
    override suspend fun close() { writer.close() }
}

/** 串行扇出，单端失败仍继续交付，关闭时逆序释放所有端。 */
public class CompositeLogSink(sinks: List<LogSink>) : LogSink {
    private val targets = sinks.toList()
    init { require(targets.isNotEmpty() && targets.distinct().size == targets.size) }
    private inline fun each(sinks: List<LogSink>, action: (LogSink) -> Unit) {
        var first: Throwable? = null
        for (sink in sinks) try { action(sink) } catch (failure: Throwable) {
            if (first == null) first = failure else first.addSuppressed(failure)
        }
        first?.let { throw it }
    }
    override fun emit(event: LogEvent) { each(targets) { it.emit(event) } }
    override suspend fun close() { each(targets.asReversed()) { it.close() } }
}
