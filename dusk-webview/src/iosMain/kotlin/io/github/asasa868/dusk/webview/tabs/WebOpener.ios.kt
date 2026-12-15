/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 苹果端外部浏览器使用系统打开地址，非法协议直接拒绝。
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.webview.tabs

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import platform.Foundation.NSURL
import platform.UIViewController
import platform.UIApplication

internal actual fun platformWebOpener(host: Any?): WebOpener = object : WebOpener {
    override fun open(url: String): Outcome<Unit> {
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            return Outcome.Failure(DuskFailure("地址不允许在外部浏览器打开", "url_blocked"))
        }
        val target = NSURL.URLWithString(url)
            ?: return Outcome.Failure(DuskFailure("外部浏览器地址无效", "external_invalid_url"))
        val presenter = host as? UIViewController
        val app = UIApplication.sharedApplication
        if (presenter != null) {
            presenter.presentViewController(
                platform.SafariServices.SFSafariViewController(uRL = target),
                animated = true,
                completion = null,
            )
        } else {
            app.openURL(target)
        }
        return Outcome.Value(Unit)
    }
}
