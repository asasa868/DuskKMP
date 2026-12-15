/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:57"
 * @version 0.1.0-alpha01
 * @description 子进程在未提交事务中异常退出，重新连接只可见已提交数据。
 */
package io.github.asasa868.dusk.storage

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.storage.crypto.*
import io.github.asasa868.dusk.storage.plugin.*
import io.github.asasa868.dusk.storage.room.*
import kotlinx.coroutines.runBlocking
import java.io.File
import java.sql.DriverManager
import kotlin.test.*

object PowerLoss {
    @JvmStatic fun main(args: Array<String>) {
        val db = DriverManager.getConnection("jdbc:sqlite:" + args[0])
        db.autoCommit = false
        db.createStatement().execute("UPDATE records SET data = 2")
        Runtime.getRuntime().halt(42)
    }
}
class DesktopStorageTest {
    private val root = File("build/fixture-" + System.nanoTime()).apply { mkdirs() }
    @Test fun persistenceAndCorruption() = runBlocking {
        val keys = mutableMapOf<String, ByteArray>()
        persistence(desktopStorage(root), DesktopKeys { alias, create -> keys.getOrPut(alias, create).copyOf() })
    }
    @Test fun powerLossAndMigration() = runBlocking<Unit> {
        val file = File(root, "power.db")
        val registry = DatabaseRegistry()
        registry.register("data", sqliteFactory(file, listOf({ db ->
            db.createStatement().execute("CREATE TABLE records(data INTEGER)")
            db.createStatement().execute("INSERT INTO records VALUES(1)")
        }, { db -> db.createStatement().execute("ALTER TABLE records ADD COLUMN tag TEXT") })))
        assertFalse(file.exists())
        val handle = (registry.open("data") as Outcome.Value).value as SqliteHandle
        assertSame(handle, (registry.open("data") as Outcome.Value).value)
        val jars = listOf(PowerLoss::class.java, Unit::class.java, org.sqlite.JDBC::class.java)
            .joinToString(File.pathSeparator) { File(it.protectionDomain.codeSource.location.toURI()).path }
        val crash = ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp", jars,
            PowerLoss::class.java.name, file.canonicalPath).inheritIO().start()
        assertEquals(42, crash.waitFor())
        registry.close()
        DriverManager.getConnection("jdbc:sqlite:" + file.canonicalPath).use { db ->
            db.createStatement().executeQuery("SELECT data,tag FROM records").use {
                assertTrue(it.next()); assertEquals(1, it.getInt(1)); assertNull(it.getString(2))
            }
        }
    }
}
