/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:02"
 * @version 0.1.0-alpha01
 * @description 内存键值替身，支持按键观察、批量写入与关闭后拒绝访问。
 */
package io.github.asasa868.dusk.testing.fakes

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.DuskLifecycleException
import io.github.asasa868.dusk.core.DuskPhase
import io.github.asasa868.dusk.storage.keyvalue.ObservableStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update

/** 值保存在内存快照中，关闭清空；每个键的观察流去重后持续推送变更。 */
public class FakeKeyValueStore(initial: Map<String, String> = emptyMap()) : ObservableStore {
    private val state = MutableStateFlow<Map<String, String>?>(initial.toMap())
    private val failures = MutableSharedFlow<DuskFailure>(extraBufferCapacity = 8)

    /** 当前完整快照；关闭后为空。 */
    public val snapshot: StateFlow<Map<String, String>?> = state.asStateFlow()

    override val errors: Flow<DuskFailure> = failures.asSharedFlow()

    private fun checkOpen(values: Map<String, String>? = state.value): Map<String, String> =
        values ?: throw DuskLifecycleException(DuskPhase.CLOSED)

    private fun checkKey(key: String) {
        require(key.isNotBlank()) { "存储键不能为空" }
    }

    override fun observe(key: String): Flow<String?> {
        checkKey(key)
        checkOpen()
        return state.takeWhile { it != null }.map { it?.get(key) }.distinctUntilChanged()
    }

    override suspend fun get(key: String): String? {
        checkKey(key)
        return checkOpen()[key]
    }

    override suspend fun put(key: String, value: String) {
        checkKey(key)
        state.update { checkOpen(it) + (key to value) }
    }

    override suspend fun remove(key: String) {
        checkKey(key)
        state.update { checkOpen(it) - key }
    }

    override suspend fun clear() {
        state.update {
            checkOpen(it)
            emptyMap()
        }
    }

    override suspend fun writeAll(values: Map<String, String>) {
        checkOpen()
        require(values.keys.none { it.isBlank() }) { "存储键不能为空" }
        state.update { checkOpen(it) + values }
    }

    override suspend fun close() {
        state.value = null
    }

    /** 模拟一次错误事件，用于验证错误通道订阅。 */
    public suspend fun emitError(failure: DuskFailure) {
        checkOpen()
        failures.emit(failure)
    }

    /** 重新打开并恢复为指定初始内容，用于测试基座重置。 */
    public fun reset(initial: Map<String, String> = emptyMap()) {
        state.value = initial.toMap()
    }
}
