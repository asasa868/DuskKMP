/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 安卓外部浏览器使用 Custom Tabs，缺少上下文或浏览器时返回明确错误。
 */
package io.github.asasa868.dusk.webview.tabs

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome

internal actual fun platformWebOpener(host: Any?): WebOpener = object : WebOpener {
    override fun open(url: String): Outcome<Unit> {
        val context = host as? Context
            ?: return Outcome.Failure(DuskFailure("缺少安卓上下文，无法打开外部浏览器", "external_context_missing"))
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            return Outcome.Failure(DuskFailure("地址不允许在外部浏览器打开", "url_blocked"))
        }
        return try {
            val intent = CustomTabsIntent.Builder().setShowTitle(true).build()
            if (context !is Activity) intent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.launchUrl(context, Uri.parse(url))
            Outcome.Value(Unit)
        } catch (_: Exception) {
            Outcome.Failure(DuskFailure("没有可用的外部浏览器", "external_browser_unavailable"))
        }
    }
}
