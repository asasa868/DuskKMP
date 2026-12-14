/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:56"
 * @version 0.1.0-alpha01
 * @description 校验连续迁移路径，默认禁止主线程与破坏性迁移。
 */
package io.github.asasa868.dusk.storage.room

import androidx.room.RoomDatabase
import androidx.room.migration.Migration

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
    override suspend fun close() { database.close() }
}
