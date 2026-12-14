/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:53"
 * @version 0.1.0-alpha01
 * @description 使用完整同步的事务日志保存版本化快照。
 */
package io.github.asasa868.dusk.storage.plugin

import io.github.asasa868.dusk.storage.keyvalue.Backend
import java.io.File
import java.sql.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json

public fun desktopStorage(directory: File): StorageLocation {
    val root = directory.canonicalFile
    return StorageLocation({ File(root, "$it.v1.db").canonicalFile.also { file -> require(file.parentFile == root) }.path }) { path ->
        withContext(Dispatchers.IO) {
            check(root.isDirectory || root.mkdirs())
            val db = DriverManager.getConnection("jdbc:sqlite:$path")
            try {
                db.createStatement().use {
                    it.execute("PRAGMA journal_mode=WAL")
                    it.execute("PRAGMA synchronous=FULL")
                    it.execute("CREATE TABLE IF NOT EXISTS snapshot (id INTEGER PRIMARY KEY, payload TEXT NOT NULL)")
                }
                JdbcBackend(db)
            } catch (error: Throwable) { db.close(); throw error }
        }
    }
}

private class JdbcBackend(private val db: Connection) : Backend {
    override suspend fun load(): Map<String, String> = withContext(Dispatchers.IO) {
        db.createStatement().use { statement ->
            statement.executeQuery("SELECT payload FROM snapshot WHERE id=1").use {
                if (it.next()) Json.decodeFromString<Map<String, String>>(it.getString(1)) else emptyMap()
            }
        }
    }
    override suspend fun save(values: Map<String, String>): Unit = withContext(Dispatchers.IO) {
        db.prepareStatement("INSERT OR REPLACE INTO snapshot VALUES(1, ?)").use {
            it.setString(1, Json.encodeToString(values))
            check(it.executeUpdate() == 1)
        }
    }
    override suspend fun close(): Unit = withContext(Dispatchers.IO) { db.close() }
}
