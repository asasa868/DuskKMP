/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 使用候选完整聚合创建独立装配计划。
 */
package consumer

/** 裁剪并复制公开装配计划，确保压缩后仍执行聚合入口。 */
fun entry(): String {
    val plan = io.github.asasa868.dusk.preset.FullPreset.plan()
    plan.disable(io.github.asasa868.dusk.logging.Logging.key)
    check(plan.fork() !== plan)
    return io.github.asasa868.dusk.state.LoadState.Success("DUSK_CONSUMER_FULL_OK").value
}
