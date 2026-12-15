/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:56"
 * @version 0.1.0-alpha01
 * @description 登记只冻结工厂，首次打开才迁移并缓存成功句柄，并提供受限自省。
 */
package io.github.asasa868.dusk.storage.room

import io.github.asasa868.dusk.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*

/** 只读表数据：二进制列以占位描述返回，敏感掩码由调用方负责。 */
public data class DatabaseTable(
    public val columns: List<String>,
    public val rows: List<List<String?>>,
    public val binaryColumns: Set<String> = emptySet(),
)

public interface DatabaseHandle : DuskResource {
    /** 已打开平台的业务表名；默认无自省实现。 */
    public fun tables(): List<String> = emptyList()
    /** 读取业务表前 limit 行，表名必须先来自 tables()；默认不支持。 */
    public suspend fun rows(table: String, limit: Int): DatabaseTable? = null
    /** 平台存储类型，用于调试面板分列展示。 */
    public val kind: String get() = "database"
}

public fun interface DatabaseFactory { public suspend fun open(): DatabaseHandle }

public class DatabaseRegistry : DuskResource {
    private val factories = MutableStateFlow<Map<String, DatabaseFactory>?>(emptyMap())
    private val opened = MutableStateFlow<Map<String, DatabaseHandle>>(emptyMap())
    private val gate = Mutex()
    public fun register(name: String, factory: DatabaseFactory) {
        require(name.isNotBlank())
        factories.update { previous ->
            checkNotNull(previous)
            require(name !in previous)
            previous + (name to factory)
        }
    }
    public suspend fun open(name: String): Outcome<DatabaseHandle> = gate.withLock {
        val factory = factories.value?.get(name) ?: return@withLock Outcome.Failure(DuskFailure("未登记数据库", "database_missing"))
        try {
            val existing = opened.value[name]
            if (existing != null) return@withLock Outcome.Value(existing)
            val handle = factory.open()
            opened.update { it + (name to handle) }
            Outcome.Value(handle)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Outcome.Failure(DuskFailure("数据库打开失败", "database_open_failed"))
        }
    }

    /** 已登记的数据库名，按名称排序；未登记返回空。 */
    public fun names(): List<String> = factories.value?.keys?.sorted().orEmpty()

    /** 已打开并缓存的句柄；未打开返回空。 */
    public fun opened(name: String): DatabaseHandle? = opened.value[name]

    override suspend fun close() {
        withContext(NonCancellable) {
            gate.withLock {
                factories.value = null
                val errors = opened.value.values.toList().asReversed().mapNotNull { runCatching { it.close() }.exceptionOrNull() }
                opened.value = emptyMap()
                errors.firstOrNull()?.let { throw it }
            }
        }
    }
}
