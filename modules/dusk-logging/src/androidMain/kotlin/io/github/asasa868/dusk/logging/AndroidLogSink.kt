package io.github.asasa868.dusk.logging

import android.util.Log

/** 安卓日志系统输出端；不持有应用或页面上下文。 */
public class AndroidLogSink : LogSink {
    override fun emit(event: LogEvent) {
        val priority = when (event.level) {
            LogLevel.DEBUG -> Log.DEBUG
            LogLevel.INFO -> Log.INFO
            LogLevel.WARN -> Log.WARN
            LogLevel.ERROR -> Log.ERROR
        }
        Log.println(priority, event.tag.take(23), formatEvent(event))
    }

    override suspend fun close() {}
}

internal actual fun platformConsoleLogSink(): LogSink = AndroidLogSink()
