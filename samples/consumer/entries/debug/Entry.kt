/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 使用候选调试配置，验证调试专属源码可链接。
 */
package consumer

/** 调用调试模块公开接口，发布变体改用纯状态入口。 */
fun entry(): String {
    val config = io.github.asasa868.dusk.debug.plugin.DebugConfig()
    check(!config.enabled)
    check(config.build == io.github.asasa868.dusk.debug.plugin.DebugBuild.RELEASE)
    return "DUSK_CONSUMER_DEBUG_OK"
}
