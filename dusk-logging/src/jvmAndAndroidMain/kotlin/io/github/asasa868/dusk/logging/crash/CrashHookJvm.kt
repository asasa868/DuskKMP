package io.github.asasa868.dusk.logging.crash

import io.github.asasa868.dusk.core.DuskResource

private class Handler(val previous: Thread.UncaughtExceptionHandler?, val report: (String) -> Unit) : Thread.UncaughtExceptionHandler {
    @Volatile var active = true
    override fun uncaughtException(thread: Thread, error: Throwable) {
        try { if (active) report(error.stackTraceToString()) } finally {
            if (previous != null) previous.uncaughtException(thread, error) else error.printStackTrace()
        }
    }
}
internal actual fun installHook(report: (String) -> Unit): DuskResource = synchronized(Handler::class.java) {
    val handler = Handler(Thread.getDefaultUncaughtExceptionHandler(), report)
    Thread.setDefaultUncaughtExceptionHandler(handler)
    object : DuskResource {
        override suspend fun close() {
            synchronized(Handler::class.java) {
                handler.active = false
                if (Thread.getDefaultUncaughtExceptionHandler() === handler) {
                    var previous = handler.previous
                    while (previous is Handler && !previous.active) previous = previous.previous
                    Thread.setDefaultUncaughtExceptionHandler(previous)
                }
            }
        }
    }
}
