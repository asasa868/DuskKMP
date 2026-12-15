/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 分别采集未预编译的冷启动首帧与启动、首页滑动路径的基线配置。
 */
package io.github.asasa868.dusk.benchmark.profile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

internal const val TARGET = "io.github.asasa868.dusk.samples.android"

@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test fun coldStart() = rule.measureRepeated(
        packageName = TARGET,
        metrics = listOf(StartupTimingMetric()),
        iterations = 10,
        startupMode = StartupMode.COLD,
        compilationMode = CompilationMode.None(),
        setupBlock = { pressHome() },
    ) { startActivityAndWait() }
}

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test fun startupAndHomeScroll() {
        rule.collect(packageName = TARGET, maxIterations = 10, stableIterations = 3) {
            pressHome()
            startActivityAndWait()
            device.waitForIdle()
            val x = device.displayWidth / 2
            check(device.swipe(x, device.displayHeight * 3 / 4, x, device.displayHeight / 4, 12))
            device.waitForIdle()
        }
    }
}
