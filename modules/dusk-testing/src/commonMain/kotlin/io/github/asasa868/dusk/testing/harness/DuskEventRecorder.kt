/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:02"
 * @version 0.1.0-alpha01
 * @description 事件顺序记录器，支持按数量等待、超时与顺序断言。
 */
package io.github.asasa868.dusk.testing.harness

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeout

/** 线程安全记录事件顺序；awaitCount 在协程虚拟时间下同样可用。 */
public class DuskEventRecorder<T> {
    private val events = MutableStateFlow<List<T>>(emptyList())

    /** 追加一个事件。 */
    public fun record(event: T) {
        events.update { it + event }
    }

    /** 返回当前事件副本。 */
    public fun snapshot(): List<T> = events.value.toList()

    /**
     * 等待至少 count 个事件并返回当时快照。
     * 协程上下文使用测试调度器时超时按虚拟时间计算；超时抛出 TimeoutCancellationException。
     */
    public suspend fun awaitCount(count: Int, timeoutMillis: Long = 10_000L): List<T> {
        require(count >= 0) { "等待数量不能为负" }
        require(timeoutMillis > 0) { "超时必须大于零" }
        if (count == 0) return snapshot()
        return withTimeout(timeoutMillis) { events.first { it.size >= count }.toList() }
    }

    /** 断言当前事件序列与期望完全一致，不一致抛出 AssertionError。 */
    public fun assertSequence(expected: List<T>) {
        val actual = snapshot()
        if (actual != expected) {
            throw AssertionError("事件顺序不符：期望 $expected，实际 $actual")
        }
    }

    /** 清空所有已记录事件。 */
    public fun clear() {
        events.value = emptyList()
    }
}
