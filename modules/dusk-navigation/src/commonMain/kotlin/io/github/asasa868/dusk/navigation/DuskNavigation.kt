/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:27"
 * @version 0.1.0-alpha01
 * @description 导航服务按句柄附着，旧宿主解绑不会影响新宿主。
 */
package io.github.asasa868.dusk.navigation

import io.github.asasa868.dusk.navigation.payload.*
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.navigation.config.*
import io.github.asasa868.dusk.navigation.h5.httpsHost
import io.github.asasa868.dusk.navigation.controller.DuskNavController
import io.github.asasa868.dusk.navigation.plugin.NavigationPlugin
import io.github.asasa868.dusk.navigation.route.DuskRoute
import kotlinx.coroutines.CoroutineScope
import io.github.asasa868.dusk.navigation.guard.DuskNavEvent
import kotlinx.coroutines.flow.*

/** 获取运行时已安装的导航服务。 */
public fun DuskRuntime.navigation(): DuskNavigation = service(NavigationPlugin.key)

/** 按宿主范围持有导航配置。 */
public class DuskNavigation(private val scope: CoroutineScope, config: DuskNavigationConfig = DuskNavigationConfig()) : DuskService() {
    private val options = NavigationPlugin.freeze(config).also(NavigationPlugin::validate)
    private class Attachment(val controller: DuskNavController)
    private val active = MutableStateFlow<Attachment?>(null)
    private val closed = MutableStateFlow(false)
    private fun checkOpen() { ensureServiceActive(); check(!closed.value) }

    /** 刷新当前宿主注入的配置仓。 */
    public suspend fun refreshRouteConfig(): RouteConfigState {
        checkOpen()
        return checkNotNull(options.resolver) { "没有配置来源" }.refresh()
    }

    private val rules get() = options.resolver?.state?.value?.config
    private fun permitted(route: DuskRoute): Boolean {
        val config = rules
        if (route is DuskRoute.Web) {
            val host = httpsHost(route.url) ?: return false
            return host in options.h5Hosts && (config == null || config.routes.any { it.enabled && host in it.h5Hosts })
        }
        return route == options.root || (route !is DuskRoute.Page || route.key in options.pages) &&
            (config == null || config.routes.any { it.id == route.key && it.enabled })
    }

    /** 创建独立控制器，非法快照恢复到配置的根页。 */
    public fun controller(saved: String? = null): DuskNavController {
        checkOpen()
        return DuskNavController(scope, options.root, saved, options.guards, options.redirectLimit, ::permitted)
    }

    /** 附着当前控制器，关闭句柄即解绑。 */
    public fun attach(controller: DuskNavController): DuskResource {
        checkOpen()
        val entry = Attachment(controller)
        active.value = entry
        if (closed.value) active.compareAndSet(entry, null)
        return object : DuskResource {
            override suspend fun close() { active.compareAndSet(entry, null) }
        }
    }
    private val notices = MutableSharedFlow<DuskNavEvent>(replay = 1)
    public val events: SharedFlow<DuskNavEvent> = notices.asSharedFlow()
    private val registration = options.routers.register { !closed.value && handleDeepLink(it) }

    /** 仅按本地声明的模式解析。 */
    public fun parseDeepLink(uri: String): DuskRoute? {
        checkOpen()
        val config = rules
        return options.links.firstNotNullOfOrNull { link ->
            link.match(uri)?.takeIf { route -> permitted(route) && (config == null || config.routes.any {
                it.enabled && it.id == route.key && link.pattern in it.deepLinks
            }) }
        }
    }

    /** 返回真表示已交给当前控制器，最终结果由守卫决定。 */
    public fun handleDeepLink(uri: String): Boolean = parseDeepLink(uri)?.let(::dispatch) ?: false

    /** 显式解析页面指令，按当前配置回退，未绑定时返回忽略。 */
    public fun navigateByPayload(json: String): RouteResolution {
        checkOpen()
        val resolution = options.registry.decode(json).fallback(rules?.fallback, ::permitted)
        if (resolution is RouteResolution.Success && !dispatch(resolution.route)) return RouteResolution.Ignored()
        return resolution
    }

    private fun dispatch(route: DuskRoute): Boolean {
        val controller = active.value?.controller
        if (controller == null) { notices.tryEmit(DuskNavEvent.NOT_ATTACHED); return false }
        controller.navigate(route)
        return true
    }

    override suspend fun close() {
        closed.value = true
        active.value = null
        registration.close()
    }
}
