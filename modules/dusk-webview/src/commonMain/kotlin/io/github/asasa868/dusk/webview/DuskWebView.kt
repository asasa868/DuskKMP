/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 网页容器模块门面，暴露当前策略与内核计数。
 */
package io.github.asasa868.dusk.webview

import io.github.asasa868.dusk.webview.core.DuskWebViewPolicy
import io.github.asasa868.dusk.webview.core.DuskWebViewRuntime

/** 网页容器模块门面。 */
public object DuskWebView {
    /** 当前生效安全策略。 */
    public fun policy(): DuskWebViewPolicy = DuskWebViewRuntime.policy()

    /** 已创建的真实内核数量。 */
    public fun kernelInitializations(): Int = DuskWebViewRuntime.kernelInitializations
}
