@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package io.github.asasa868.dusk.core

import io.github.asasa868.dusk.core.file.BrowserFileAccess
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.system.*
import kotlin.test.*
import kotlin.js.JsAny
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest

private fun testFile(): JsAny = js("new File([new Uint8Array(70001)], 'example.bin')")
private fun openTarget(ready: (JsAny) -> Unit, failed: () -> Unit): Unit = js("navigator.storage.getDirectory().then(d=>d.getFileHandle('dusk-test-copy.bin',{create:true})).then(ready).catch(failed)")
private fun removeTarget(): Unit = js("navigator.storage.getDirectory().then(d=>d.removeEntry('dusk-test-copy.bin'))")

class BrowserPlatformTest {
    @Test fun documentSubscriptionsAndHistory() = runTest {
        val owner = BrowserHost(this)
        val runtime = owner.host.initialize(plan = PluginPlan())
        assertFalse(platformCapabilities().status("app", "memoryTrim").available)
        val monitor = BrowserNetworkMonitor()
        monitor.start()
        monitor.start()
        assertNotNull(monitor.isConnected.value)
        monitor.stop()
        assertNull(monitor.isConnected.value)
        val permission = BrowserPermissionRequester()
        assertEquals(PermissionStatus.UNSUPPORTED, permission.requestAwait(listOf(Permission.LOCAL_NETWORK))[Permission.LOCAL_NETWORK])
        assertIs<Outcome.Unsupported>(permission.openSettings())
        val pages = BrowserPageLauncher("test") { id, value -> assertEquals("reader", id); assertEquals("4", value) }
        val contract = PageContract<Int, Int>("reader", { it.toString() }, { it.toInt() })
        val reply = async(start = CoroutineStart.UNDISPATCHED) { pages.to(contract, 4) }
        assertTrue(pages.finish("5"))
        assertEquals(Outcome.Value(5), reply.await())
        assertFalse(pages.back())
        pages.close()
        owner.close()
        assertFalse(owner.foreground.value)
        assertEquals(DuskPhase.CLOSED, runtime.snapshot().phase)
    }

    @Test fun copiesBrowserFileAndRejectsExpiredHandle() = runTest {
        val access = BrowserFileAccess("test")
        val source = access.selected(testFile())
        assertEquals("example.bin", access.stat(source).name)
        val target = CompletableDeferred<JsAny>()
        openTarget({ target.complete(it) }, { target.completeExceptionally(IllegalStateException("OPFS")) })
        val destination = access.selected(target.await())
        try {
            assertEquals(Outcome.Value(70001L), access.copyTo(source, destination))
            assertEquals(70001L, access.stat(destination).sizeBytes)
            assertFails { access.stat(access.selected(testFile(), 0)) }
        } finally { removeTarget() }
    }
}
