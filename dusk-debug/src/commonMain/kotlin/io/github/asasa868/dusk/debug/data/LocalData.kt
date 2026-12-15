/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:32"
 * @version 0.1.0-alpha01
 * @description 本地存储与数据库行的脱敏视图，限制行数并仅保留二进制大小。
 */
package io.github.asasa868.dusk.debug.data

import io.github.asasa868.dusk.debug.network.Redaction

/** 已登记键值仓的一条脱敏条目。 */
public data class DuskDataStoreEntry(
    public val key: String,
    public val value: String?,
    public val sizeBytes: Long,
    public val masked: Boolean = false,
    public val binary: Boolean = false,
)

/** 业务表一行的脱敏视图；敏感列值为掩码，二进制列仅为大小占位。 */
public data class DuskDataRow(
    public val columns: List<String>,
    public val values: List<String?>,
    public val maskedColumns: Set<String> = emptySet(),
    public val binaryColumns: Set<String> = emptySet(),
)

/** 兼容方案草案中的短名称。 */
public typealias Entry = DuskDataStoreEntry
public typealias Row = DuskDataRow

internal object LocalDataRules {
    private val systemTables = setOf(
        "android_metadata", "room_master_table", "information_schema", "pg_catalog", "sqlite_sequence",
    )

    fun isSystemTable(name: String): Boolean {
        val lower = name.lowercase()
        return lower.startsWith("sqlite_") || lower in systemTables
    }

    fun entry(key: String, value: String): DuskDataStoreEntry {
        val size = value.encodeToByteArray().size.toLong()
        if (Redaction.sensitive(key)) return DuskDataStoreEntry(key, "***", size, masked = true)
        val binary = value.any { it.code < 0x20 && it != '\n' && it != '\r' && it != '\t' } ||
            value.any { it.code == 0x7f }
        if (binary) return DuskDataStoreEntry(key, null, size, binary = true)
        return DuskDataStoreEntry(key, value, size)
    }

    fun row(columns: List<String>, values: List<String?>, binaryColumns: Set<String>): DuskDataRow {
        val masked = mutableSetOf<String>()
        val binary = mutableSetOf<String>()
        val mapped = columns.mapIndexed { index, column ->
            when {
                Redaction.sensitive(column) -> { masked += column; "***" }
                column in binaryColumns -> { binary += column; values.getOrNull(index) }
                else -> values.getOrNull(index)
            }
        }
        return DuskDataRow(columns, mapped, masked, binary)
    }
}
