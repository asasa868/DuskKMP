/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 推送延迟插件，仅在显式激活延迟批次时启用共享客户端。
 */
package io.github.asasa868.dusk.push.plugin

import io.github.asasa868.dusk.core.DuskContext
import io.github.asasa868.dusk.core.DuskPlugin
import io.github.asasa868.dusk.core.ResourceBinding
import io.github.asasa868.dusk.core.ServiceKey
import io.github.asasa868.dusk.core.plugin.InitStage
import io.github.asasa868.dusk.push.DuskPush

/** 默认延迟激活的推送插件；配置冻结时复制，避免宿主后续修改生效。 */
public object PushPlugin : DuskPlugin<PushConfig, PushRuntime> {
    override val key: ServiceKey<PushRuntime> = ServiceKey("push")

    override val defaultStage: InitStage = InitStage.DEFERRED

    override fun freeze(configuration: PushConfig): PushConfig = configuration.copy()

    override suspend fun create(context: DuskContext, configuration: PushConfig): ResourceBinding<PushRuntime> {
        if (configuration.enabled) {
            if (configuration.host != null) DuskPush.attachHost(configuration.host)
            DuskPush.shared.activate(context.scope, configuration)
        }
        return ResourceBinding(PushRuntime())
    }
}
