/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 通过框架延迟装配通道，在宿主退出时注销订阅。
 */
package io.github.asasa868.dusk.recipes.plugin

import io.github.asasa868.dusk.core.plugin.InitStage
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.ProcessPolicy
import io.github.asasa868.dusk.push.DuskPush
import io.github.asasa868.dusk.push.adapter.DuskPushChannelAdapter
import io.github.asasa868.dusk.push.plugin.PushConfig
import io.github.asasa868.dusk.push.plugin.PushPlugin

/** 每个进程由一个宿主安装推送。激活前撤回同意时，调用取消登记以清理等待队列。 */
class PushRecipe(private val channel: DuskPushChannelAdapter) {
    fun register(plan: PluginPlan, route: (String) -> Boolean, host: Any? = null) {
        plan.install(PushPlugin, PushConfig(host = host, router = route))
        plan.stage(PushPlugin.key, InitStage.DEFERRED, ProcessPolicy.MAIN_ONLY)
        DuskPush.client().register(channel)
    }

    suspend fun cancel() { DuskPush.client().unregister(channel.id) }
}
