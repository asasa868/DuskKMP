/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 仅在测试源集中消费候选测试时钟，覆盖正常、边界与拒绝分支。
 */
package consumer

import io.github.asasa868.dusk.testing.fakes.FakeDuskClock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** 验证测试工具确实可从已发布候选坐标执行。 */
class TestingConsumerTest {
    @Test
    fun advancesAndResets() {
        val clock = FakeDuskClock(10L)
        clock.advanceBy(5L)
        assertEquals(15L, clock.now().toEpochMilliseconds())
        clock.reset()
        assertEquals(0L, clock.millis.value)
    }

    @Test
    fun acceptsZeroAtUpperBound() {
        val clock = FakeDuskClock(Long.MAX_VALUE)
        clock.advanceBy(0L)
        assertEquals(Long.MAX_VALUE, clock.millis.value)
    }

    @Test
    fun rejectsInvalidAdvanceWithoutChangingTime() {
        val clock = FakeDuskClock(Long.MAX_VALUE)
        assertFailsWith<IllegalArgumentException> { clock.advanceBy(-1L) }
        assertFailsWith<IllegalArgumentException> { clock.advanceBy(1L) }
        assertEquals(Long.MAX_VALUE, clock.millis.value)
    }
}
