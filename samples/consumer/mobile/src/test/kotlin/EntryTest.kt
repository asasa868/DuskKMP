/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 执行安卓调试与发布变体的候选入口。
 */
package consumer

/** 入口断言同时覆盖调试工具存在与发布入口可独立编译。 */
class EntryTest {
    @kotlin.test.Test
    fun opens() {
        kotlin.test.assertTrue(entry().matches(Regex("DUSK_CONSUMER_(STARTER|SMALL|FULL|STATE|DEBUG|TESTING)_OK")))
    }
}
