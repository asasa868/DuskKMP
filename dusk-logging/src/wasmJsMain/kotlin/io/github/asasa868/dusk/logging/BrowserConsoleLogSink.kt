package io.github.asasa868.dusk.logging

/** 浏览器控制台输出端，使用语言运行时的控制台桥接，不访问磁盘路径。 */
public class BrowserConsoleLogSink : LogSink {
    override fun emit(event: LogEvent) { println(formatEvent(event)) }
    override suspend fun close() {}
}

internal actual fun platformConsoleLogSink(): LogSink = BrowserConsoleLogSink()
