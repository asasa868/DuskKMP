/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:56"
 * @version 0.1.0-alpha01
 * @description 登记只冻结工厂，首次打开才迁移并缓存成功句柄。
 */
package io.github.asasa868.dusk.storage.room

import io.github.asasa868.dusk.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*

public interface DatabaseHandle : DuskResource
public fun interface DatabaseFactory { public suspend fun open(): DatabaseHandle }

public class DatabaseRegistry : DuskResource {
    private val factories = MutableStateFlow<Map<String, DatabaseFactory>?>(emptyMap())
    private val opened = mutableMapOf<String, DatabaseHandle>()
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
        try { Outcome.Value(opened.getOrPut(name) { factory.open() }) }
        catch (error: Exception) {
            if (error is CancellationException) throw error
            Outcome.Failure(DuskFailure("数据库打开失败", "database_open_failed"))
        }
    }
    override suspend fun close() {
        withContext(NonCancellable) {
            gate.withLock {
                factories.value = null
                val errors = opened.values.toList().asReversed().mapNotNull { runCatching { it.close() }.exceptionOrNull() }
                opened.clear()
                errors.firstOrNull()?.let { throw it }
            }
        }
    }
}
