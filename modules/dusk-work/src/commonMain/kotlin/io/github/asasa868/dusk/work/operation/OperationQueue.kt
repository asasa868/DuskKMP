/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 串行提交幂等键和重试次数，处理器由宿主每次启动时重新登记。
 */
package io.github.asasa868.dusk.work.operation

import io.github.asasa868.dusk.storage.keyvalue.ObservableStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.uuid.Uuid

@Serializable
public data class DuskOperationRequest(
    val key: String, val handler: String, val payload: String, val maxAttempts: Int = 5,
) {
    init { require(key.isNotBlank() && handler.isNotBlank() && maxAttempts in 1..32) }
}
@Serializable
public data class DuskPendingOperation(
    val id: String, val request: DuskOperationRequest, val attempts: Int = 0, val dueMillis: Long = 0,
    internal val download: Boolean = false, internal val unmetered: Boolean = false,
)
/** 服务端仍需按请求键去重，返回失败会按指数退避重放。 */
public fun interface DuskOperationHandler { public suspend fun execute(request: DuskOperationRequest): Boolean }
public class DuskOperationWorker(private val handler: DuskOperationHandler) {
    public suspend fun run(request: DuskOperationRequest): Boolean = try { handler.execute(request) }
    catch (error: Exception) { if (error is CancellationException) throw error else false }
}
internal fun now() = Clock.System.now().toEpochMilliseconds()
internal fun backoff(attempt: Int) = (1000L shl (attempt - 1).coerceIn(0, 12)).coerceAtMost(3600000L)
private val transactions = Mutex()
internal class OperationQueue(private val store: ObservableStore) {
    private val key = "work.queue.v1"
    private fun decode(raw: String?) = raw?.let { Json.decodeFromString<List<DuskPendingOperation>>(it) }.orEmpty()
    val entries = store.observe(key).map(::decode)
    suspend fun snapshot() = decode(store.get(key))
    private suspend fun <T> transaction(change: (MutableList<DuskPendingOperation>) -> T): T = transactions.withLock {
        val before = snapshot()
        val next = before.toMutableList()
        val result = change(next)
        if (next != before) store.put(key, Json.encodeToString(next.toList()))
        result
    }
    suspend fun enqueue(req: DuskOperationRequest, download: Boolean, strict: Boolean) = transaction { list ->
        val existing = list.firstOrNull { it.download == download && it.request.key == req.key }
        if (existing != null) {
            require(existing.request == req && existing.unmetered == strict) { "幂等键与已保存请求冲突" }
            existing
        } else DuskPendingOperation(Uuid.random().toString(), req, download = download, unmetered = strict).also(list::add)
    }
    suspend fun remove(id: String?) = transaction { list ->
        list.filter { id == null || it.id == id }.also { list.removeAll(it.toSet()) }
    }
    suspend fun failed(entry: DuskPendingOperation): DuskPendingOperation? = transaction { list ->
        val index = list.indexOf(entry)
        if (index < 0) return@transaction null
        val attempt = entry.attempts + 1
        if (attempt >= entry.request.maxAttempts) {
            list.removeAt(index)
            null
        } else entry.copy(attempts = attempt, dueMillis = now() + backoff(attempt)).also { list[index] = it }
    }
}
