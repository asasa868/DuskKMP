/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:56"
 * @version 0.1.0-alpha01
 * @description 在同一事务中运行逐版迁移和版本标记。
 */
package io.github.asasa868.dusk.storage.room

import java.io.File
import java.sql.*
import kotlinx.coroutines.*

public class SqliteHandle(public val connection: Connection) : DatabaseHandle {
    override val kind: String get() = "sqlite"
    override fun tables(): List<String> = connection.createStatement().use { statement ->
        statement.executeQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' " +
            "AND name NOT IN ('android_metadata','room_master_table') ORDER BY name").use { result ->
            buildList { while (result.next()) result.getString(1)?.let { add(it) } }
        }
    }
    override suspend fun rows(table: String, limit: Int): DatabaseTable? = withContext(Dispatchers.IO) {
        if (table !in tables()) return@withContext null
        val count = limit.coerceIn(0, 500)
        val quoted = table.replace("\"", "\"\"")
        connection.prepareStatement("SELECT * FROM \"$quoted\" LIMIT ?").use { statement ->
            statement.setInt(1, count)
            statement.executeQuery().use { result ->
                val meta = result.metaData
                val columns = (1..meta.columnCount).map { meta.getColumnName(it) }
                val binary = mutableSetOf<String>()
                val rows = ArrayList<List<String?>>()
                while (result.next()) {
                    rows += columns.indices.map { index ->
                        val value = result.getObject(index + 1)
                        when (value) {
                            null -> null
                            is ByteArray -> {
                                binary += columns[index]
                                "<binary:" + value.size + " bytes>"
                            }
                            else -> value.toString()
                        }
                    }
                }
                DatabaseTable(columns, rows, binary)
            }
        }
    }
    override suspend fun close(): Unit = withContext(Dispatchers.IO) { connection.close() }
}
public fun sqliteFactory(file: File, migrations: List<(Connection) -> Unit>): DatabaseFactory {
    val steps = migrations.toList()
    require(steps.isNotEmpty())
    return DatabaseFactory {
        withContext(Dispatchers.IO) {
            val db = DriverManager.getConnection("jdbc:sqlite:" + file.canonicalPath)
            try {
                db.autoCommit = false
                db.createStatement().use { query ->
                    val version = query.executeQuery("PRAGMA user_version").use { check(it.next()); it.getInt(1) }
                    require(version in 0..steps.size)
                    steps.drop(version).forEach { it(db) }
                    query.execute("PRAGMA user_version=" + steps.size)
                }
                db.commit()
                db.autoCommit = true
                SqliteHandle(db)
            } catch (error: Throwable) { db.close(); throw error }
        }
    }
}
