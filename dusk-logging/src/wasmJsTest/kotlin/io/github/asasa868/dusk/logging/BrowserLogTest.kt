package io.github.asasa868.dusk.logging

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.BrowserFileAccess
import io.github.asasa868.dusk.logging.crash.*
import io.github.asasa868.dusk.logging.file.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import kotlin.time.*

private fun emitRejection(): Unit = js("globalThis.dispatchEvent(new CustomEvent('unhandledrejection'))")
private fun readRecords(name: String, done: (String) -> Unit): Unit = js("""
(() => {
    const request = indexedDB.open('dusk.logs.' + name);
    request.onerror = () => done('error');
    request.onsuccess = () => {
        const db = request.result;
        const read = db.transaction('records').objectStore('records').getAll();
        read.onsuccess = () => { db.close(); indexedDB.deleteDatabase('dusk.logs.' + name); done(JSON.stringify(read.result)); };
        read.onerror = () => { db.close(); done('error'); };
    };
})()
""")

class BrowserLogTest {
    @Test fun rotatesIndexedDbAndUnhooksRejections() = runTest {
        val name = Clock.System.now().toEpochMilliseconds().toString()
        val sink = RotatingLogSink(BrowserFileAccess("test").directory(name), 1)
        val runtime = Dusk.create { install(Logging, LoggingConfiguration(true, sink = sink)) }
        sink.emit(LogEvent(Instant.fromEpochMilliseconds(0), Duration.ZERO, LogLevel.INFO, "test", "expired", emptyMap()))
        var calls = 0
        val hook = CrashPlugin.install(CrashOptions(runtime.service(Logging.key), setOf("unhandledrejection")) { calls++ })
        try { emitRejection() } finally { hook.close() }
        emitRejection()
        assertEquals(1, calls)
        runtime.close()
        sink.close()
        assertNull(sink.lastError.value)
        val result = CompletableDeferred<String>()
        readRecords("test." + name) { result.complete(it) }
        val records = result.await()
        assertTrue("dusk.crash" in records && "expired" !in records && "unhandledrejection" !in records, records)
    }
}
