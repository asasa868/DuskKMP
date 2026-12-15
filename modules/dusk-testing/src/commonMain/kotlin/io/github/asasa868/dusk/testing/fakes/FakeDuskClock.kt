/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:02"
 * @version 0.1.0-alpha01
 * @description 可控假时钟，只能手动推进且不依赖真实墙钟。
 */
package io.github.asasa868.dusk.testing.fakes

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.Clock
import kotlin.time.Instant

/** 线性推进的测试时钟；时间只随 advanceBy 或 set 改变。 */
public class FakeDuskClock(initialMillis: Long = 0L) : Clock {
    private val state = MutableStateFlow(initialMillis)

    /** 当前毫秒值流，便于测试观察时间变化。 */
    public val millis: StateFlow<Long> = state.asStateFlow()

    override fun now(): Instant = Instant.fromEpochMilliseconds(state.value)

    /** 向前推进给定毫秒数；不允许倒退与负值。 */
    public fun advanceBy(ms: Long) {
        require(ms >= 0L) { "时钟只能向前推进" }
        state.update { current ->
            require(current <= Long.MAX_VALUE - ms) { "时钟推进超出毫秒范围" }
            current + ms
        }
    }

    /** 直接设定当前毫秒值。 */
    public fun set(millis: Long) {
        state.value = millis
    }

    /** 重置为指定初始值。 */
    public fun reset(initialMillis: Long = 0L) {
        state.value = initialMillis
    }
}
