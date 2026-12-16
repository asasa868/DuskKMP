/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 保存宿主提供的启动观测时间，冷进程隔离与首帧边界由平台采集器证明。
 */
package io.github.asasa868.dusk.benchmark.profile

internal data class StartupSample(val elapsedMs: Double) {
    init { require(elapsedMs.isFinite() && elapsedMs > 0) }
}

internal class StartupScenario(private val elapsedSinceLaunchMs: () -> Double) {
    /** 只校验时钟值，不能据此证明进程冷启动或首帧已经呈现。 */
    fun measureColdStart(): StartupSample = StartupSample(elapsedSinceLaunchMs())
}
