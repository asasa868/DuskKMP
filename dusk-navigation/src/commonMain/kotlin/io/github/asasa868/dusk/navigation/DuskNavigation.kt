/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:27"
 * @version 0.1.0-alpha01
 * @description 导航服务按句柄附着，旧宿主解绑不会影响新宿主。
 */
package io.github.asasa868.dusk.navigation

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.navigation.config.DuskNavigationConfig
import io.github.asasa868.dusk.navigation.controller.DuskNavController
import io.github.asasa868.dusk.navigation.plugin.NavigationPlugin
import io.github.asasa868.dusk.navigation.route.DuskRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow

/** 获取运行时已安装的导航服务。 */
public fun DuskRuntime.navigation(): DuskNavigation = service(NavigationPlugin.key)

/** 按宿主范围持有导航配置。 */
public class DuskNavigation(private val scope: CoroutineScope, config: DuskNavigationConfig = DuskNavigationConfig()) : DuskService() {
    private val options = NavigationPlugin.freeze(config).also(NavigationPlugin::validate)
    private class Attachment(val controller: DuskNavController)
    private val active = MutableStateFlow<Attachment?>(null)
    private val closed = MutableStateFlow(false)
    private fun checkOpen() { ensureServiceActive(); check(!closed.value) }

    /** 创建独立控制器，非法快照恢复到配置的根页。 */
    public fun controller(saved: String? = null): DuskNavController {
        checkOpen()
        return DuskNavController(scope, options.root, saved, options.guards, options.redirectLimit) {
            it == options.root || it !is DuskRoute.Page || it.key in options.pages
        }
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
    override suspend fun close() { closed.value = true; active.value = null }
}
