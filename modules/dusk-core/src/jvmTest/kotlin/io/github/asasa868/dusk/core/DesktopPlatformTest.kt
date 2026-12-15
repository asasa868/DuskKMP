package io.github.asasa868.dusk.core

import io.github.asasa868.dusk.core.file.DesktopFileAccess
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.system.*
import java.awt.Frame
import java.awt.GraphicsEnvironment
import javax.swing.SwingUtilities
import kotlin.io.path.createTempDirectory
import kotlin.test.*
import kotlinx.coroutines.*

class DesktopPlatformTest {
    @Test fun selectedFilesAndNetwork() = runBlocking {
        val dir = createTempDirectory().toFile()
        try {
            val access = DesktopFileAccess("test")
            val source = dir.resolve("original.txt").apply { writeBytes(ByteArray(70000) { it.toByte() }) }
            val target = dir.resolve("copy.txt")
            val ref = access.selected(source)
            assertEquals(70000L, access.stat(ref).sizeBytes)
            assertEquals(Outcome.Value(70000L), access.copyTo(ref, access.selected(target)))
            assertContentEquals(source.readBytes(), target.readBytes())
            assertFails { access.stat(access.selected(source, 0)) }
            assertFails { DesktopFileAccess("test").stat(ref) }
            val monitor = DesktopNetworkMonitor()
            monitor.start()
            try { assertNotNull(monitor.isConnected.value) } finally { monitor.stop() }
            assertNull(monitor.isConnected.value)
        } finally { dir.deleteRecursively() }
    }

    @Test fun lastWindowClosesHost() {
        if (GraphicsEnvironment.isHeadless()) {
            assertFalse(platformCapabilities().status("app", "foreground").available)
            return
        }
        val owner = DesktopHost(CoroutineScope(Dispatchers.Default))
        runBlocking { owner.host.initialize(plan = PluginPlan()) }
        SwingUtilities.invokeAndWait {
            val window = Frame("Dusk test")
            owner.attach(window)
            owner.attach(window)
            window.setSize(200, 100)
            window.isVisible = true
            val permission = DesktopPermissionRequester(window) { fail() }
            runBlocking { assertEquals(PermissionStatus.UNSUPPORTED, permission.requestAwait(listOf(Permission.CAMERA))[Permission.CAMERA]) }
            val launcher = DesktopPageLauncher { _, _, _ -> Frame("Page") }
            val contract = PageContract<String, String>("test", { it }, { it })
            assertTrue(launcher.offAll(contract, "test"))
            assertTrue(launcher.back())
            assertFalse(launcher.back())
            window.dispose()
        }
        runBlocking { withTimeout(5000) { while (owner.host.initializationSnapshot().phase != DuskPhase.CLOSED) delay(10) } }
        assertFalse(owner.foreground.value)
        println("Dusk desktop window disposed CLOSED")
    }
}
