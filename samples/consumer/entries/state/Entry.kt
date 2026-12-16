/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 只通过状态候选坐标消费成功状态。
 */
package consumer

/** 提供无界面、网络和测试工具的生产入口。 */
fun entry(): String = io.github.asasa868.dusk.state.LoadState.Success("DUSK_CONSUMER_STATE_OK").value
