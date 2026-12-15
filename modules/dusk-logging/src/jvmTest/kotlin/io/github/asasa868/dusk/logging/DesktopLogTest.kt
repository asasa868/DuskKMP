package io.github.asasa868.dusk.logging

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.DesktopFileAccess
import io.github.asasa868.dusk.logging.crash.*
import io.github.asasa868.dusk.logging.file.*
import kotlinx.coroutines.runBlocking
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class DesktopLogTest {
    @Test fun rotatesAndForwardsRedactedCrash() = runBlocking {
        val dir = createTempDirectory().toFile()
        val old = dir.resolve("dusk-2000-01-01.log").apply { writeText("old") }
        val other = dir.resolve("other.log").apply { writeText("keep") }
        val sink = RotatingLogSink(DesktopFileAccess("test").selected(dir), 2)
        val runtime = Dusk.create { install(Logging, LoggingConfiguration(true, sink = sink)) }
        val original = Thread.getDefaultUncaughtExceptionHandler()
        var forwarded = false
        val sentinel = Thread.UncaughtExceptionHandler { _, _ -> forwarded = true }
        try {
            Thread.setDefaultUncaughtExceptionHandler(sentinel)
            var message = ""
            val hook = CrashPlugin.install(CrashOptions(runtime.service(Logging.key), setOf("private-value")) { message = it })
            try {
                Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), IllegalStateException("probe private-value"))
            } finally { hook.close() }
            assertSame(sentinel, Thread.getDefaultUncaughtExceptionHandler())
            assertTrue(forwarded)
            assertTrue("probe" in message && "private-value" !in message)
            assertFalse(old.exists())
            assertEquals("keep", other.readText())
            val line = dir.listFiles()!!.single { it.name.startsWith("dusk-") }.readText()
            assertTrue("probe" in line && "private-value" !in line)
            assertNull(sink.lastError.value)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(original)
            runtime.close()
            sink.close()
            dir.deleteRecursively()
        }
        Unit
    }
}
