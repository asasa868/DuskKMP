/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 验证已发布的入口可运行。
 */
package consumer

/** 验证虚拟机与浏览器均真实执行候选库入口。 */
class EntryTest {
    @kotlin.test.Test fun opens() {
        kotlin.test.assertTrue(entry().matches(Regex("DUSK_CONSUMER_(STARTER|SMALL|FULL|STATE|DEBUG|TESTING)_OK")))
    }
}
