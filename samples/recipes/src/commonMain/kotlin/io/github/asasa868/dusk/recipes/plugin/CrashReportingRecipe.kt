/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 用框架崩溃钩子将脱敏文本转交宿主上报器。
 */
package io.github.asasa868.dusk.recipes.plugin

import io.github.asasa868.dusk.core.plugin.InitStage
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.ProcessPolicy
import io.github.asasa868.dusk.logging.DuskLogger
import io.github.asasa868.dusk.logging.crash.CrashOptions
import io.github.asasa868.dusk.logging.crash.CrashPlugin

fun interface CrashAdapter {
    fun report(error: Throwable)
}

/** 只转发框架脱敏后的文本，不附原异常或其原因链。日志实例由宿主持有。 */
fun CrashAdapter.register(plan: PluginPlan, logger: DuskLogger, sensitiveValues: Set<String>) {
    plan.install(CrashPlugin, CrashOptions(logger, sensitiveValues) { safe ->
        report(IllegalStateException(safe))
    })
    plan.stage(CrashPlugin.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
}

/** 模拟安卓渠道，仅记录已脱敏事件，不加载厂商组件。 */
class SimulatedCrashAdapter(val channel: Channel) : CrashAdapter {
    enum class Channel { BUGLY, CRASHLYTICS }
    private val events = mutableListOf<String>()
    val records: List<String> get() = events.toList()
    override fun report(error: Throwable) {
        events.add("模拟 " + channel.name + " " + error.message.orEmpty())
    }
}
