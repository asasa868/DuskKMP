@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class)
package io.github.asasa868.dusk.logging.crash

import io.github.asasa868.dusk.core.DuskResource
import kotlin.native.*

internal actual fun installHook(report: (String) -> Unit): DuskResource {
    val previous = getUnhandledExceptionHook()
    val handler: ReportUnhandledExceptionHook = { error ->
        try { report(error.stackTraceToString()) } finally {
            if (previous != null) previous(error) else terminateWithUnhandledException(error)
        }
    }
    setUnhandledExceptionHook(handler)
    return object : DuskResource {
        override suspend fun close() {
            if (getUnhandledExceptionHook() === handler) setUnhandledExceptionHook(previous)
        }
    }
}
