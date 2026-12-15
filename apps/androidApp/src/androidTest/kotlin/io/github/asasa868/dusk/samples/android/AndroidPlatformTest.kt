package io.github.asasa868.dusk.samples.android

import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.AndroidFileAccess
import io.github.asasa868.dusk.core.plugin.*
import io.github.asasa868.dusk.core.system.*
import io.github.asasa868.dusk.logging.*
import io.github.asasa868.dusk.logging.crash.*
import io.github.asasa868.dusk.logging.file.RotatingLogSink
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AndroidPlatformTest {
    @Test fun activityResultPermissionAndNetwork() {
        ActivityScenario.launch(ProbeActivity::class.java).use { scenario ->
            lateinit var activity: ProbeActivity
            scenario.onActivity { activity = it }
            val app = activity.application as DuskApplication
            assertEquals(ProcessRole.MAIN, app.duskHost.role)
            assertTrue(activity.events.foreground.value)
            val monitor = AndroidNetworkMonitor(app)
            monitor.start()
            try {
                assertNotNull(monitor.isConnected.value)
                runBlocking(Dispatchers.Main) {
                    val permissions = activity.permissions.requestAwait(listOf(Permission.CAMERA))
                    assertEquals(PermissionStatus.DENIED, permissions[Permission.CAMERA])
                    val contract = PageContract<Int, Int>("echo", { it.toString() }, { it.toInt() })
                    assertEquals(Outcome.Value(17), withTimeout(20000) { activity.pages.to(contract, 17) })
                }
            } finally {
                monitor.stop()
                runBlocking(Dispatchers.Main) { activity.events.close() }
            }
            assertNull(monitor.isConnected.value)
            assertFalse(activity.events.foreground.value)
        }
    }

    @Test fun contentCopyRotationAndCrashForwarding() = runBlocking {
        val app = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(app.cacheDir, "dusk-probe").apply { mkdirs() }
        val access = AndroidFileAccess("probe", app.contentResolver)
        fun uri(file: File) = FileProvider.getUriForFile(app, app.packageName + ".probe", file)
        val source = File(dir, "source.txt").apply { writeBytes(ByteArray(70000) { it.toByte() }) }
        val target = File(dir, "copy.txt")
        val ref = access.selected(uri(source))
        assertEquals(70000L, access.stat(ref).sizeBytes)
        assertEquals(Outcome.Value(70000L), access.copyTo(ref, access.selected(uri(target))))
        assertArrayEquals(source.readBytes(), target.readBytes())
        assertTrue(access.copyTo(access.selected(uri(source), 0), access.selected(uri(target))) is Outcome.Failure)
        val old = File(dir, "dusk-2000-01-01.log").apply { writeText("old") }
        val sink = RotatingLogSink(access.directory(dir), 1)
        val runtime = Dusk.create { install(Logging, LoggingConfiguration(true, sink = sink)) }
        val original = Thread.getDefaultUncaughtExceptionHandler()
        var forwarded = false
        val previous = Thread.UncaughtExceptionHandler { _, _ -> forwarded = true }
        try {
            Thread.setDefaultUncaughtExceptionHandler(previous)
            val hook = CrashPlugin.install(CrashOptions(runtime.service(Logging.key), setOf("probe-private")))
            try {
                Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), Exception("probe-private"))
            } finally { hook.close() }
            assertTrue(forwarded)
            assertSame(previous, Thread.getDefaultUncaughtExceptionHandler())
            assertFalse(old.exists())
            val text = dir.listFiles()!!.single { it.name.endsWith(".log") }.readText()
            assertTrue("dusk.crash" in text && "probe-private" !in text)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(original)
            runtime.close()
            sink.close()
            dir.deleteRecursively()
        }
        Unit
    }
}
