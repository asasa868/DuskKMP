/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 由宿主作用域持有任务运行时，持久仓由调用方提供。
 */
package io.github.asasa868.dusk.work.plugin

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.work.runtime.*

public object WorkPlugin : DuskPlugin<WorkConfig, DuskWorkRuntime> {
    override val key: ServiceKey<DuskWorkRuntime> = ServiceKey("work")
    override fun freeze(configuration: WorkConfig): WorkConfig = configuration
    override suspend fun create(context: DuskContext, configuration: WorkConfig): ResourceBinding<DuskWorkRuntime> =
        ResourceBinding(DuskWorkRuntime(configuration, context.scope))
}
