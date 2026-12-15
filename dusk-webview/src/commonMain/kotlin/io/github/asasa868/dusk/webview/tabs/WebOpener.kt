/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 外部浏览器兜底入口：策略校验、禁用拒绝与平台打开分离。
 */
package io.github.asasa868.dusk.webview.tabs

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.webview.core.DuskWebViewRuntime
import io.github.asasa868.dusk.webview.core.WebPolicy

/** 外部浏览器打开契约。 */
public fun interface WebOpener {
    /** 打开地址；禁用、策略阻止或平台不可用时返回错误。 */
    public fun open(url: String): Outcome<Unit>
}

/** 外部浏览器入口；Android 使用 Custom Tabs，桌面使用 Desktop.browse，网页需用户手势且隔离 opener。 */
public class DuskCustomTabs(
    private val host: Any? = null,
    private val policy: WebPolicy = DuskWebViewRuntime.policy(),
    private val disabled: Boolean = false,
    private val opener: WebOpener = platformWebOpener(host),
) : WebOpener {
    override fun open(url: String): Outcome<Unit> {
        if (disabled) return Outcome.Failure(DuskFailure("外部浏览器已禁用", "external_browser_disabled"))
        if (!policy.isUrlAllowed(url)) return Outcome.Failure(DuskFailure("地址不允许在外部浏览器打开", "url_blocked"))
        return opener.open(url)
    }
}

internal expect fun platformWebOpener(host: Any?): WebOpener
