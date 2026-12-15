/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 桌面外部浏览器兜底使用 Desktop.browse，桌面环境不支持时返回明确不可用。
 */
package io.github.asasa868.dusk.webview.tabs

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import java.awt.Desktop
import java.net.URI

internal actual fun platformWebOpener(host: Any?): WebOpener = object : WebOpener {
    override fun open(url: String): Outcome<Unit> {
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            return Outcome.Failure(DuskFailure("地址不允许在外部浏览器打开", "url_blocked"))
        }
        return try {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Outcome.Unsupported("webview.external", "desktop_browse_unavailable")
            } else {
                Desktop.getDesktop().browse(URI(url))
                Outcome.Value(Unit)
            }
        } catch (_: Exception) {
            Outcome.Failure(DuskFailure("外部浏览器打开失败", "external_open_failed"))
        }
    }
}
