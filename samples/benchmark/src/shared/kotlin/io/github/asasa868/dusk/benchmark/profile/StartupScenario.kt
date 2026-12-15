/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 保存每次启动观测的原始时间，拒绝无效时钟值。
 */
package io.github.asasa868.dusk.benchmark.profile

internal data class StartupSample(val elapsedMs: Double) {
    init { require(elapsedMs.isFinite() && elapsedMs > 0) }
}

internal class StartupScenario(private val elapsedSinceLaunchMs: () -> Double) {
    fun measureColdStart(): StartupSample = StartupSample(elapsedSinceLaunchMs())
}
