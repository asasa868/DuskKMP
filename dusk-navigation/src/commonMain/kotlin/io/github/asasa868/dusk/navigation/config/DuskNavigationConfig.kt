/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:27"
 * @version 0.1.0-alpha01
 * @description 冻结根页与宿主页面许可。
 */
package io.github.asasa868.dusk.navigation.config

import io.github.asasa868.dusk.navigation.payload.DuskRouteRegistry
import io.github.asasa868.dusk.core.system.UriRouters
import io.github.asasa868.dusk.navigation.deeplink.DuskDeepLink
import io.github.asasa868.dusk.navigation.guard.DuskNavGuard
import io.github.asasa868.dusk.navigation.route.DuskRoute

/** 注册阶段复制所有集合，宿主仍拥有注入的外部服务。 */
public data class DuskNavigationConfig(
    public val root: DuskRoute = DuskRoute.Home,
    public val registry: DuskRouteRegistry = DuskRouteRegistry(),
    public val resolver: DuskRouteConfigResolver? = null,
    public val h5Hosts: Set<String> = emptySet(),
    public val routers: UriRouters = UriRouters(),
    public val links: List<DuskDeepLink> = emptyList(),
    public val guards: List<DuskNavGuard> = emptyList(),
    public val redirectLimit: Int = 8,
    public val pages: Set<String> = emptySet(),
)
