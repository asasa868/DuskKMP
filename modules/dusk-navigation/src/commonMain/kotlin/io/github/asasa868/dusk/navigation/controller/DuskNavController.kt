/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:27"
 * @version 0.1.0-alpha01
 * @description 用独立栈项标识和带版本快照恢复导航。
 */
package io.github.asasa868.dusk.navigation.controller

import io.github.asasa868.dusk.navigation.route.DuskRoute
import io.github.asasa868.dusk.navigation.guard.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import kotlin.uuid.Uuid

/** 同一路由多次入栈时，标识彼此独立。 */
@Serializable
@ConsistentCopyVisibility
public data class NavEntry internal constructor(public val route: DuskRoute, public val id: String = Uuid.random().toString(),
    internal val result: RouteResult? = null,
)

@Serializable
private data class Snapshot(val schema: Int, val entries: List<NavEntry>)

/** 由宿主提供协程范围，控制器是页面栈的唯一写入方。 */
public class DuskNavController(
    private val scope: CoroutineScope,
    root: DuskRoute = DuskRoute.Home,
    saved: String? = null,
    guards: List<DuskNavGuard> = emptyList(),
    redirectLimit: Int = 8,
    private val accepts: (DuskRoute) -> Boolean = { true },
) : DuskNavResultStore {
    private val chain = GuardChain(guards, redirectLimit)
    private val notices = MutableSharedFlow<DuskNavEvent>(replay = 1, extraBufferCapacity = 16)
    public val events: SharedFlow<DuskNavEvent> = notices.asSharedFlow()
    private val gate = Mutex()
    private val state = MutableStateFlow(restore(saved) ?: listOf(NavEntry(root)))
    public val stack: StateFlow<List<NavEntry>> = state.asStateFlow()

    private fun restore(saved: String?): List<NavEntry>? {
        if (saved == null) return null
        return try {
            val snapshot = Json.decodeFromString<Snapshot>(saved)
            snapshot.entries.takeIf { list ->
                snapshot.schema == 1 && list.isNotEmpty() && list.map { it.id }.distinct().size == list.size &&
                    list.all { Uuid.parseOrNull(it.id) != null && accepts(it.route) }
            }
        } catch (_: IllegalArgumentException) { null }
    }

    /** 将当前完整栈交给宿主保存。 */
    public fun save(): String = Json.encodeToString(Snapshot(1, state.value))
    /** 异步入栈，返回可取消任务。 */
    public fun navigate(route: DuskRoute): Job = scope.launch(start = CoroutineStart.UNDISPATCHED) { navigateAndAwait(route) }
    /** 异步替换栈顶。 */
    public fun replace(route: DuskRoute): Job = scope.launch(start = CoroutineStart.UNDISPATCHED) { replaceAndAwait(route) }
    /** 等待入栈，拒绝时返回假。 */
    public suspend fun navigateAndAwait(route: DuskRoute): Boolean = push(route, false)
    /** 等待替换，拒绝时保留原栈。 */
    public suspend fun replaceAndAwait(route: DuskRoute): Boolean = push(route, true)

    private suspend fun push(route: DuskRoute, replace: Boolean): Boolean = gate.withLock {
        val before = state.value
        val target = chain.resolve(route) { notices.tryEmit(it) } ?: return@withLock false
        if (!accepts(target)) return@withLock false
        currentCoroutineContext().ensureActive()
        state.compareAndSet(before, (if (replace) before.dropLast(1) else before) + NavEntry(target))
    }

    override fun finish(key: String, result: RouteResult) {
        state.update { entries ->
            val index = entries.indexOfFirst { it.id == key }
            require(index >= 0 && index < entries.lastIndex && entries[index].result == null)
            entries.take(index) + entries[index].copy(result = result)
        }
    }

    override suspend fun results(key: String): RouteResult {
        while (true) {
            val entries = state.first { list -> list.none { it.id == key && it.result == null } }
            val receiver = entries.find { it.id == key } ?: throw CancellationException("接收页已离栈")
            val next = entries.map { if (it.id == key) it.copy(result = null) else it }
            if (state.compareAndSet(entries, next)) return checkNotNull(receiver.result)
        }
    }

    /** 仅在存在上一页时弹出。 */
    public fun pop(): Boolean {
        val before = state.value
        return before.size > 1 && state.compareAndSet(before, before.dropLast(1))
    }
    /** 回到最近匹配的页面或指定栈项，找不到时保持原样。 */
    public fun popTo(key: String): Boolean {
        val before = state.value
        val index = before.indexOfLast { it.id == key || it.route.key == key }
        return index >= 0 && state.compareAndSet(before, before.take(index + 1))
    }
    /** 以新根替换全部栈项。 */
    public fun reset(root: DuskRoute) {
        require(accepts(root))
        state.value = listOf(NavEntry(root))
    }
}
