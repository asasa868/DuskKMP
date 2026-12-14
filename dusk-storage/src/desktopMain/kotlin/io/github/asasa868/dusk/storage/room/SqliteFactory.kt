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
