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
import androidx.test.uiautomator.UiScrollable
import androidx.test.uiautomator.UiSelector
import io.github.asasa868.dusk.benchmark.BenchmarkEvidence
import kotlinx.serialization.json.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

internal const val TARGET = "io.github.asasa868.dusk.samples.android"

@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test fun coldStart() {
        BenchmarkEvidence.write("m9-startup-environment.json", buildJsonObject {
            BenchmarkEvidence.environment().forEach { (key, value) -> put(key, value) }
            put("startupMode", "cold")
            put("compilationMode", "none")
            put("iterations", 10)
            put("measurementBoundary", "android-startup-timing-metric")
            put("baselineProfileComparison", "not-measured")
        })
        BenchmarkEvidence.requirePageSize()
        rule.measureRepeated(
            packageName = TARGET,
            metrics = listOf(StartupTimingMetric()),
            iterations = 10,
            startupMode = StartupMode.COLD,
            compilationMode = CompilationMode.None(),
            setupBlock = { pressHome() },
        ) { startActivityAndWait() }
    }
}

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test fun startup() {
        BenchmarkEvidence.write("m9-startup-profile-environment.json", BenchmarkEvidence.environment())
        BenchmarkEvidence.requirePageSize()
        rule.collect(packageName = TARGET, maxIterations = 10, stableIterations = 3, includeInStartupProfile = true) {
            pressHome()
            startActivityAndWait()
        }
    }

    @Test fun startupAndHomeScroll() {
        BenchmarkEvidence.write("m9-baseline-environment.json", BenchmarkEvidence.environment())
        BenchmarkEvidence.requirePageSize()
        rule.collect(packageName = TARGET, maxIterations = 10, stableIterations = 3) {
            pressHome()
            startActivityAndWait()
            val home = UiScrollable(UiSelector().packageName(TARGET).scrollable(true))
            check(home.waitForExists(10_000)) { "首页滚动区域未就绪" }
            // 以实际滚动事件确认路径被执行，不能把坐标注入成功视为页面已滚动。
            check(home.setAsVerticalList().scrollForward()) { "首页没有发生向前滚动" }
            device.waitForIdle()
        }
    }
}
