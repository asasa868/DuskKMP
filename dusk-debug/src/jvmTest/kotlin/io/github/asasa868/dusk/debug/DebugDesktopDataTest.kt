/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:35"
 * @version 0.1.0-alpha01
 * @description 桌面真实 SQLite 与文件存储验证行数上限、系统表排除、二进制占位和脱敏导出。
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
import io.github.asasa868.dusk.storage.plugin.desktopStorage
import io.github.asasa868.dusk.storage.room.DatabaseRegistry
import io.github.asasa868.dusk.storage.room.sqliteFactory
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class DebugDesktopDataTest {
    @Test fun sqliteRowsLimitsMasksAndExport() {
        runBlocking {
        val root = File("build/m8-debug-" + System.nanoTime()).apply { mkdirs() }
        try {
            val registry = DatabaseRegistry()
            val file = File(root, "app.db")
            registry.register("app", sqliteFactory(file, listOf({ db ->
                db.createStatement().use { statement ->
                    statement.execute("CREATE TABLE users(id INTEGER PRIMARY KEY, email TEXT, avatar BLOB, note TEXT)")
                }
                db.prepareStatement("INSERT INTO users VALUES(?, ?, ?, ?)").use { insert ->
                    for (i in 1..520) {
                        insert.setInt(1, i)
                        insert.setString(2, "mail$i@example.com")
                        insert.setBytes(3, byteArrayOf(1, 2, 3, 4))
                        insert.setString(4, "note-$i")
                        insert.executeUpdate()
                    }
                }
            })))
            val storage = StorageRuntime(desktopStorage(File(root, "store")))
            val store = storage.store("demo")
            store.put("auth_token", "secret-token")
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
                assertIs<Outcome.Value<*>>(registry.open("app"))
                assertEquals(listOf("app"), debug.roomDatabaseNames())
                assertEquals(listOf("users"), debug.roomTables("app"))
                assertTrue(debug.rows("app", "sqlite_sequence").isEmpty())
                assertTrue(debug.rows("app", "android_metadata").isEmpty())
                assertTrue(debug.rows("unregistered", "users").isEmpty())
                assertTrue(debug.rows("app", "not_a_table").isEmpty())

                val limited = debug.rows("app", "users", 1000)
                assertEquals(500, limited.size)
                assertEquals(listOf("id", "email", "avatar", "note"), limited.first().columns)
                assertEquals("***", limited.first().values[1])
                assertTrue("email" in limited.first().maskedColumns)
                assertTrue("avatar" in limited.first().binaryColumns)
                assertEquals("<binary:4 bytes>", limited.first().values[2])
                assertEquals("note-1", limited.first().values[3])
                assertEquals(3, debug.rows("app", "users", 3).size)
                assertEquals(1, debug.rows("app", "users", 0).size)
                assertEquals(500, debug.rows("app", "users", 500).size)

                assertEquals(listOf("demo"), debug.dataStoreNames())
                val entries = debug.dataStoreEntries("demo").associateBy { it.key }
                assertTrue(entries.getValue("auth_token").masked)
                assertEquals("***", entries.getValue("auth_token").value)
                assertEquals("visible", entries.getValue("profile").value)
                assertTrue(entries.getValue("blob").binary)
                assertFalse(entries.getValue("blob").value?.contains('\u0000') == true)

                val export = debug.exportDiagnostics()
                assertTrue(export.contains("network.records=0"))
                assertTrue(export.contains("dataStores=demo:3"))
                assertTrue(export.contains("databases=app:1"))
                listOf("secret-token", "visible", "mail1@example.com", "note-1", "root@example.com").forEach { value ->
                    assertFalse(export.contains(value), "导出泄漏 $value")
                }
            } finally {
                host.close()
                storage.close()
                registry.close()
            }
        } finally {
            root.deleteRecursively()
        }
        }
    }
}
