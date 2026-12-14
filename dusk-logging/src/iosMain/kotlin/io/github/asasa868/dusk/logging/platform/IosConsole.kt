package io.github.asasa868.dusk.logging

import platform.Foundation.NSLog

internal actual fun platformConsoleLogSink(): LogSink = object : LogSink {
    private var closed = false
    override fun emit(event: LogEvent) { check(!closed); NSLog("%@", formatEvent(event)) }
    override suspend fun close() { closed = true }
}
