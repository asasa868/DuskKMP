/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:02"
 * @version 0.1.0-alpha01
 * @description 手动完成挂起授权请求的权限替身，支持取消后自动清理待决项。
 */
package io.github.asasa868.dusk.testing.fakes

import io.github.asasa868.dusk.core.system.Permission
import io.github.asasa868.dusk.core.system.PermissionRequester
import io.github.asasa868.dusk.core.system.PermissionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update

/** 请求挂起直到调用 completePending；取消时 finally 自动移除待决项。 */
public class FakePermissionRequester : PermissionRequester() {
    private data class Pending(val key: Permission, val deferred: CompletableDeferred<PermissionStatus>)

    private val closed = MutableStateFlow(false)
    private val queue = MutableStateFlow<List<Pending>>(emptyList())
    private val history = MutableStateFlow<List<Permission>>(emptyList())

    /** 已收到的权限请求顺序。 */
    public val requested: StateFlow<List<Permission>> = history.asStateFlow()

    /** 当前尚未完成的请求数。 */
    public val pendingCount: Int get() = queue.value.count { !it.deferred.isCompleted }

    protected override suspend fun request(key: Permission): PermissionStatus {
        if (closed.value) throw CancellationException("测试授权已关闭")
        val deferred = CompletableDeferred<PermissionStatus>()
        val pending = Pending(key, deferred)
        queue.update { it + pending }
        history.update { it + key }
        try {
            if (closed.value) throw CancellationException("测试授权已关闭")
            return deferred.await()
        } finally {
            queue.update { it - pending }
        }
    }

    /** 按默认授予完成最早一个待决请求。 */
    public fun completePending() {
        completePending(PermissionStatus.GRANTED)
    }

    /** 用指定结果完成最早一个待决请求；无待决请求时无副作用。 */
    public fun completePending(status: PermissionStatus) {
        val next = queue.value.firstOrNull { !it.deferred.isCompleted } ?: return
        if (next.deferred.complete(status)) queue.update { it - next }
    }

    /** 依次完成当前全部待决请求。 */
    public fun completeAllPending(status: PermissionStatus = PermissionStatus.GRANTED) {
        queue.getAndUpdate { emptyList() }.forEach { it.deferred.complete(status) }
    }

    /** 拒绝仍在等待串行授权锁的旧请求。 */
    internal fun close() {
        closed.value = true
        reset()
    }

    /** 清空记录并取消挂起请求。 */
    public fun reset() {
        history.value = emptyList()
        queue.getAndUpdate { emptyList() }.forEach { it.deferred.cancel() }
    }
}
