/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:35"
 * @version 0.1.0-alpha01
 * @description 网页真实 IndexedDB 对象仓与浏览器存储验证脱敏、二进制占位和行数上限。
 */
package io.github.asasa868.dusk.debug

import io.github.asasa868.dusk.core.DuskEnvironment
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.plugin.DuskHost
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.ProcessRole
import io.github.asasa868.dusk.debug.plugin.DebugBuild
import io.github.asasa868.dusk.debug.plugin.DebugConfig
import io.github.asasa868.dusk.debug.plugin.DebugPlugin
import io.github.asasa868.dusk.storage.plugin.StorageRuntime
import io.github.asasa868.dusk.storage.plugin.browserStorage
import io.github.asasa868.dusk.storage.room.DatabaseRegistry
import io.github.asasa868.dusk.storage.room.IndexedHandle
import io.github.asasa868.dusk.storage.room.indexedFactory
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.test.runTest
import kotlin.js.JsAny
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

private fun createUsersStore(db: JsAny): Unit = js("db.createObjectStore('users', { keyPath: 'id' })")

private fun seedUsers(db: JsAny, done: () -> Unit): Unit = js("""
(() => {
  const tx = db.transaction('users', 'readwrite');
  const store = tx.objectStore('users');
  const base = Date.now();
  for (let i = 1; i <= 520; i++) {
    store.put({ id: i, email: 'mail' + i + '@example.com', avatar: new Uint8Array([1,2,3,4]), note: 'note-' + i, ts: base });
  }
  tx.oncomplete = () => done();
  tx.onerror = () => done();
})()
""")

class DebugBrowserDataTest {
    @Test fun indexedDbRowsMaskingLimitAndExport() = runTest {
        val suffix = Random.nextInt(100_000, 999_999)
        val registry = DatabaseRegistry()
        registry.register("app", indexedFactory("m8.debug.$suffix", listOf({ createUsersStore(it) })))
        val handle = (registry.open("app") as Outcome.Value).value as IndexedHandle
        suspendCoroutine<Unit> { continuation -> seedUsers(handle.database) { continuation.resume(Unit) } }
        val storage = StorageRuntime(browserStorage("m8.store.$suffix"))
        val store = storage.store("demo")
        store.put("auth_token", "browser-secret")
        store.put("profile", "visible")
        store.put("blob", "a\u0000b")
        val host = DuskHost(ProcessRole.MAIN)
        val plan = PluginPlan().apply {
            install(DebugPlugin, DebugConfig(
                enabled = true, build = DebugBuild.DEBUG, storage = storage,
                databaseRegistry = registry, host = host,
            ))
        }
        val runtime = host.initialize(DuskEnvironment(closeTimeoutMillis = 2_000L), plan)
        try {
            val debug = runtime.service(DebugPlugin.key).debug
            assertTrue(debug.available)
            assertEquals(listOf("app"), debug.roomDatabaseNames())
            assertEquals(listOf("users"), debug.roomTables("app"))
            assertTrue(debug.rows("app", "sqlite_sequence").isEmpty())
            assertTrue(debug.rows("app", "missing").isEmpty())
            val rows = debug.rows("app", "users", 1000)
            assertEquals(500, rows.size)
            val first = rows.first()
            assertEquals("***", first.values[first.columns.indexOf("email")])
            assertTrue("email" in first.maskedColumns)
            assertTrue("avatar" in first.binaryColumns)
            assertTrue(first.values[first.columns.indexOf("avatar")].orEmpty().startsWith("<binary:4 bytes>"))
            assertEquals("note-1", first.values[first.columns.indexOf("note")])
            assertEquals(2, debug.rows("app", "users", 2).size)

            assertEquals(listOf("demo"), debug.dataStoreNames())
            val entries = debug.dataStoreEntries("demo").associateBy { it.key }
            assertTrue(entries.getValue("auth_token").masked)
            assertEquals("***", entries.getValue("auth_token").value)
            assertEquals("visible", entries.getValue("profile").value)
            assertTrue(entries.getValue("blob").binary)

            val export = debug.exportDiagnostics()
            assertTrue(export.contains("dataStores=demo:3"))
            assertTrue(export.contains("databases=app:1"))
            listOf("browser-secret", "visible", "mail1@example.com", "note-1").forEach { value ->
                assertFalse(export.contains(value), "导出泄漏 $value")
            }
            assertIs<Any>(Outcome.Value(Unit))
        } finally {
            host.close()
            storage.close()
            registry.close()
        }
    }
}
