/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 通过旧聚合坐标消费原有状态、网络与日志接口。
 */
package consumer

/** 保持旧聚合消费者的生产模块接口可达。 */
fun entry(): String {
    check(io.github.asasa868.dusk.logging.Logging.key.name == "logging")
    check(io.github.asasa868.dusk.network.Network.key.name == "network")
    return io.github.asasa868.dusk.state.LoadState.Success("DUSK_CONSUMER_STARTER_OK").value
}
