/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 把导航白名单、加载超时、渲染进程崩溃自愈与规范化释放收敛为状态机。
 */
package io.github.asasa868.dusk.webview.core

import kotlin.time.Clock

/** 恢复动作结论。 */
public enum class Recovery { RECREATE, RELOAD, GIVE_UP, IGNORE }

/** 被控制器驱动的网页视图抽象。 */
public interface WebViewHost {
    public fun loadUrl(url: String)
    public fun reload()
    public fun recreate()
    public fun detachClient()
    public fun removeFromParent()
    public fun destroy()
    public fun isDestroyed(): Boolean
}

/** 网页控制器公开契约。 */
public interface WebController {
    public fun onTimeout(): Recovery
    public fun onRenderProcessGone(): Recovery
    public fun release()
}

/** 网页安全控制器，超时只重载一次，崩溃恢复次数有上限。 */
public class DuskWebViewController(
    private val host: WebViewHost,
    private val policy: WebPolicy = DuskWebViewRuntime.policy(),
    private val clockMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val maxRecoveries: Int = DEFAULT_MAX_RECOVERIES,
) : WebController {
    private var pageStartedAt: Long? = null
    private var timeoutHandled = false
    private var recoveries = 0

    init { require(maxRecoveries >= 0) { "最大恢复次数不得为负数" } }

    /** 视图是否已释放。 */
    public var isReleased: Boolean = false
        private set

    /** 已执行的崩溃恢复次数。 */
    public val recoveryCount: Int get() = recoveries

    /** 需要拦截时返回真。 */
    public fun shouldInterceptNavigation(url: String): Boolean = !policy.isUrlAllowed(url)

    /** 页面开始加载，记录超时起点；非法地址回到空白页。 */
    public fun onPageStarted(url: String) {
        if (isReleased) return
        if (!policy.isUrlAllowed(url)) {
            host.loadUrl(BLANK_PAGE)
            return
        }
        pageStartedAt = clockMillis()
        timeoutHandled = false
    }

    /** 页面加载完成，清除超时计时。 */
    public fun onPageFinished() { pageStartedAt = null }

    /** SSL 错误处置永远取消。 */
    public fun onSslError(url: String, primaryError: Int): DuskSslDecision =
        policy.sslErrorDecision(url, primaryError)

    override fun onTimeout(): Recovery {
        if (isReleased || timeoutHandled) return Recovery.IGNORE
        val startedAt = pageStartedAt ?: return Recovery.IGNORE
        if (clockMillis() - startedAt < policy.timeoutSeconds * 1_000L) return Recovery.IGNORE
        timeoutHandled = true
        pageStartedAt = clockMillis()
        host.reload()
        return Recovery.RELOAD
    }

    override fun onRenderProcessGone(): Recovery {
        if (isReleased || host.isDestroyed()) return Recovery.GIVE_UP
        if (recoveries >= maxRecoveries) return Recovery.GIVE_UP
        recoveries++
        host.recreate()
        return Recovery.RECREATE
    }

    override fun release() {
        if (isReleased) return
        isReleased = true
        host.detachClient()
        host.removeFromParent()
        host.destroy()
    }

    public companion object {
        /** 默认最大恢复次数。 */
        public const val DEFAULT_MAX_RECOVERIES: Int = 1
        /** 空白页地址。 */
        public const val BLANK_PAGE: String = "about:blank"
    }
}
