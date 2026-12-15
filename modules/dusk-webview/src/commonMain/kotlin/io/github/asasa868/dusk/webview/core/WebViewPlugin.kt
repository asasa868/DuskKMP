/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 网页容器插件只在安装时冻结安全策略，不创建任何内核实例。
 */
package io.github.asasa868.dusk.webview.core

import io.github.asasa868.dusk.core.DuskContext
import io.github.asasa868.dusk.core.DuskPlugin
import io.github.asasa868.dusk.core.ResourceBinding
import io.github.asasa868.dusk.core.ServiceKey

/** 内置网页容器插件。 */
public object WebViewPlugin : DuskPlugin<WebViewConfig, DuskWebViewRuntime> {
    override val key: ServiceKey<DuskWebViewRuntime> = ServiceKey("webview")

    override fun freeze(configuration: WebViewConfig): WebViewConfig =
        configuration.copy(allowedSchemes = configuration.allowedSchemes.toSet())

    override fun validate(configuration: WebViewConfig) { configuration.snapshot() }

    override suspend fun create(context: DuskContext, configuration: WebViewConfig): ResourceBinding<DuskWebViewRuntime> {
        val policy = configuration.snapshot()
        if (kotlin.coroutines.coroutineContext[IsolatedWebPolicy] == null) DuskWebViewRuntime.install(policy)
        return ResourceBinding(DuskWebViewRuntime(policy))
    }
}
