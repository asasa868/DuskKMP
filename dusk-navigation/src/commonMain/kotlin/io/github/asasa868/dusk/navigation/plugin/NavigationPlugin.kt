/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:27"
 * @version 0.1.0-alpha01
 * @description 按宿主生命周期装配导航。
 */
package io.github.asasa868.dusk.navigation.plugin

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.navigation.DuskNavigation
import io.github.asasa868.dusk.navigation.config.DuskNavigationConfig
import io.github.asasa868.dusk.navigation.route.validId

/** 只在当前运行时安装导航。 */
public object NavigationPlugin : DuskPlugin<DuskNavigationConfig, DuskNavigation> {
    override val key: ServiceKey<DuskNavigation> = ServiceKey("navigation")
    override fun freeze(configuration: DuskNavigationConfig): DuskNavigationConfig =
        configuration.copy(h5Hosts = configuration.h5Hosts.toSet(), links = configuration.links.toList(), guards = configuration.guards.toList(), pages = configuration.pages.toSet())
    override fun validate(configuration: DuskNavigationConfig) { require(configuration.h5Hosts.all({ io.github.asasa868.dusk.navigation.h5.validHost(it) }))
        require(configuration.redirectLimit in 0..64)
        require(configuration.pages.all(::validId)) }
    override suspend fun create(context: DuskContext, configuration: DuskNavigationConfig): ResourceBinding<DuskNavigation> =
        ResourceBinding(DuskNavigation(context.scope, configuration))
}
