/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:02"
 * @version 0.1.0-alpha01
 * @description 管理插件装配阶段、进程策略与独立计划副本。
 */
package io.github.asasa868.dusk.core.plugin

import io.github.asasa868.dusk.core.*

/** 启动服务先于延迟服务安装。 */
public enum class InitStage { STARTUP, DEFERRED }
/** 安装策略按宿主的进程角色筛选。 */
public enum class ProcessPolicy { ALL, MAIN_ONLY }
/** 标记预设、业务追加和显式替换。 */
public enum class PluginSource { BUILT_IN, CUSTOM, REPLACEMENT }
/** 宿主角色无法识别时拒绝创建。 */
public enum class ProcessRole { MAIN, SECONDARY, UNKNOWN }

/** 单次使用的装配计划，登记时复制配置，启动前统一冻结并校验全图。 */
public class PluginPlan {
    private val builder = DuskBuilder()
    private val entries = linkedMapOf<ServiceKey<*>, InitializationEntry>()
    private var frozen = false

    /** 安装业务插件，同名插件必须显式替换。 */
    public fun <C : Any, S : DuskService> install(plugin: DuskPlugin<C, S>, configuration: C) {
        builder.install(plugin, configuration)
        entries[plugin.key] = InitializationEntry(plugin.key.name, PluginSource.CUSTOM, stage = plugin.defaultStage)
    }

    /** 登记宿主提供的预设。 */
    public fun <C : Any, S : DuskService> preset(plugin: DuskPlugin<C, S>, configuration: C) {
        install(plugin, configuration)
        entries[plugin.key] = entries.getValue(plugin.key).copy(source = PluginSource.BUILT_IN)
    }

    /** 仅替换同一键，保留原阶段与进程策略。 */
    public fun <C : Any, S : DuskService> replace(plugin: DuskPlugin<C, S>, configuration: C) {
        builder.replace(plugin, configuration)
        entries[plugin.key] = entries.getValue(plugin.key).copy(source = PluginSource.REPLACEMENT)
    }

    /** 禁装后剩余插件仍须满足全部依赖。 */
    public fun disable(key: ServiceKey<*>) {
        builder.disable(key)
        entries.remove(key)
    }

    /** 为已登记的插件指定阶段与进程。 */
    public fun stage(key: ServiceKey<*>, at: InitStage, process: ProcessPolicy = ProcessPolicy.ALL) {
        check(!frozen)
        entries[key] = entries.getValue(key).copy(stage = at, process = process)
    }

    /** 按登记快照复制装配计划，保留阶段与进程策略。外部借用资源仍由插件配置控制。 */
    public fun fork(): PluginPlan = PluginPlan().also { next ->
        builder.copyInto(next.builder)
        next.entries.putAll(entries)
    }

    internal fun freeze(role: ProcessRole): List<Pair<Registration, InitializationEntry>> {
        frozen = true
        return builder.freeze().map { registration ->
            val entry = entries.getValue(registration.key)
            for (key in registration.dependencies) {
                val dependency = entries.getValue(key)
                require(entry.stage == InitStage.DEFERRED || dependency.stage == InitStage.STARTUP) { "启动组件依赖延迟组件" }
                require(entry.process == ProcessPolicy.MAIN_ONLY || dependency.process == ProcessPolicy.ALL) { "跨进程依赖缺失" }
            }
            val skip = role != ProcessRole.MAIN && entry.process == ProcessPolicy.MAIN_ONLY
            registration to if (skip) entry.copy(state = PluginInstallState.SKIPPED) else entry
        }
    }
}
