/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:34"
 * @version 0.1.0-alpha01
 * @description 冻结认证配置并交付运行时服务。
 */
package io.github.asasa868.dusk.auth.plugin

import io.github.asasa868.dusk.auth.DuskAuth
import io.github.asasa868.dusk.auth.credential.DuskAuthConfig
import io.github.asasa868.dusk.core.*

/** 按宿主安装认证，服务不持有全局活动。 */
public object AuthPlugin : DuskPlugin<DuskAuthConfig, DuskAuth> {
    override val key: ServiceKey<DuskAuth> = ServiceKey("auth")
    override fun freeze(configuration: DuskAuthConfig): DuskAuthConfig = configuration.copy()
    override suspend fun create(context: DuskContext, configuration: DuskAuthConfig): ResourceBinding<DuskAuth> =
        ResourceBinding(DuskAuth(configuration.gateway))
}
