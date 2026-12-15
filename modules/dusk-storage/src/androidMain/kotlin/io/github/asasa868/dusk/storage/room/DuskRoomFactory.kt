/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:56"
 * @version 0.1.0-alpha01
 * @description 校验连续迁移路径，默认禁止主线程与破坏性迁移。
 */
package io.github.asasa868.dusk.storage.room

import android.database.Cursor
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

public class RoomOptions(
    public val version: Int, migrations: List<Migration> = emptyList(),
    public val journal: RoomDatabase.JournalMode = RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING,
    public val debug: Boolean = false, public val mainThread: Boolean = false, public val destructive: Boolean = false,
) {
    public val migrations: List<Migration> = migrations.toList()
    init {
        require(version > 0 && (debug || !mainThread && !destructive))
        require(migrations.all { it.startVersion > 0 && it.startVersion < it.endVersion && it.endVersion <= version })
        require(migrations.distinctBy { it.startVersion to it.endVersion }.size == migrations.size)
        if (!destructive) {
            val reachable = mutableSetOf(version)
            for (step in migrations.sortedByDescending { it.endVersion }) if (step.endVersion in reachable) reachable.add(step.startVersion)
            require(reachable.size == version)
        }
    }
}
public fun <T : RoomDatabase> configureRoom(builder: RoomDatabase.Builder<T>, opts: RoomOptions): RoomDatabase.Builder<T> {
    builder.setJournalMode(opts.journal).addMigrations(*opts.migrations.toTypedArray())
    if (opts.debug && opts.mainThread) builder.allowMainThreadQueries()
    if (opts.debug && opts.destructive) builder.fallbackToDestructiveMigration(true)
    return builder
}
public class RoomHandle<T : RoomDatabase>(public val database: T) : DatabaseHandle {
    override val kind: String get() = "room"
    override fun tables(): List<String> {
        val db = database.openHelper.readableDatabase
        return db.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' " +
            "AND name NOT IN ('android_metadata','room_master_table') ORDER BY name").use { cursor ->
            buildList { while (cursor.moveToNext()) { cursor.getString(0)?.let { add(it) } } }
        }
    }
    override suspend fun rows(table: String, limit: Int): DatabaseTable? = withContext(Dispatchers.IO) {
        val allowed = tables()
        if (table !in allowed) return@withContext null
        val count = limit.coerceIn(0, 500)
        val quoted = table.replace("\"", "\"\"")
        database.openHelper.readableDatabase.query("SELECT * FROM \"$quoted\" LIMIT $count").use { cursor ->
            val columns = cursor.columnNames.toList()
            val binary = mutableSetOf<String>()
            val rows = ArrayList<List<String?>>()
            while (cursor.moveToNext()) {
                rows += columns.indices.map { index ->
                    when (cursor.getType(index)) {
                        Cursor.FIELD_TYPE_NULL -> null
                        Cursor.FIELD_TYPE_BLOB -> {
                            binary += columns[index]
                            val size = cursor.getBlob(index)?.size ?: 0
                            "<binary:" + size + " bytes>"
                        }
                        Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index).toString()
                        Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index).toString()
                        else -> cursor.getString(index)
                    }
                }
            }
            DatabaseTable(columns, rows, binary)
        }
    }
    override suspend fun close() { database.close() }
}
