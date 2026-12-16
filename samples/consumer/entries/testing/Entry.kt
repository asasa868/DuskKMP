/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 测试工具保持在测试源集，生产入口仅使用状态。
 */
package consumer

/** 生产源码不引用测试模块，测试源集另行验证专属接口。 */
fun entry(): String = io.github.asasa868.dusk.state.LoadState.Success("DUSK_CONSUMER_TESTING_OK").value
