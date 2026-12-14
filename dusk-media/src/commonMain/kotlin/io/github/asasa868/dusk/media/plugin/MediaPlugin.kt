/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 冻结媒体配置并把运行时交由宿主管理。
 */
package io.github.asasa868.dusk.media.plugin

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.media.config.*

public object MediaPlugin : DuskPlugin<DuskMediaConfig, DuskMediaRuntime> {
    override val key: ServiceKey<DuskMediaRuntime> = ServiceKey("media")
    override fun freeze(configuration: DuskMediaConfig): DuskMediaConfig = configuration.copy()
    override suspend fun create(context: DuskContext, configuration: DuskMediaConfig): ResourceBinding<DuskMediaRuntime> =
        ResourceBinding(DuskMediaRuntime(configuration))
}
