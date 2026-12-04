package io.github.asasa868.dusk.logging

/** 桌面标准错误输出端；单条事件通过线程安全的输出流完整写入。 */
public class JvmConsoleLogSink : LogSink {
    override fun emit(event: LogEvent) { System.err.println(formatEvent(event)) }
    override suspend fun close() {}
}

internal actual fun platformConsoleLogSink(): LogSink = JvmConsoleLogSink()
