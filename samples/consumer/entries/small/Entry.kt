/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 仅通过状态与网络候选坐标创建小组合入口。
 */
package consumer

/** 同时引用两个已选择模块，避免只解析未消费。 */
fun entry(): String {
    check(io.github.asasa868.dusk.network.Network.key.name == "network")
    return io.github.asasa868.dusk.state.LoadState.Success("DUSK_CONSUMER_SMALL_OK").value
}
