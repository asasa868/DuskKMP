/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 安卓桥传输：优先 WebMessageListener 按来源注入，旧内核退化为仅主框架持有的 token 包装通道。
 */
package io.github.asasa868.dusk.webview.core

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.webview.bridge.DuskJsBridge
import io.github.asasa868.dusk.webview.bridge.Origin
import io.github.asasa868.dusk.webview.bridge.WebMessage
import java.security.SecureRandom

/** 页面主框架加载钩子。 */
internal interface AndroidBridgeInstallation {
    fun onMainFrameStarted()
    fun onMainFrameFinished()
}

internal fun installAndroidJsBridge(
    view: WebView,
    pageUrl: () -> String?,
    bridge: DuskJsBridge,
): AndroidBridgeInstallation {
    bridge.attachTransport(AndroidJsBridgeTransport(view))
    return installWebMessageListener(view, bridge) ?: installTokenInterface(view, pageUrl, bridge)
}

private fun installWebMessageListener(view: WebView, bridge: DuskJsBridge): AndroidBridgeInstallation? {
    val supported = runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }.getOrDefault(false)
    if (!supported) return null
    val rules = bridge.allowedOrigins.ifEmpty { setOf("*") }
    return try {
        WebViewCompat.addWebMessageListener(view, JS_INTERFACE_NAME, rules) { _, message, sourceOrigin, isMainFrame, _ ->
            // 仅接受主框架消息，子框架即使被注入对象也不能进入桥。
            if (!isMainFrame) return@addWebMessageListener
            val raw = message.data ?: return@addWebMessageListener
            val origin = Origin.parse(sourceOrigin.toString())
            if (origin == null) {
                bridge.close()
            } else {
                bridge.onMessage(origin, raw)
            }
        }
        object : AndroidBridgeInstallation {
            override fun onMainFrameStarted() = Unit
            override fun onMainFrameFinished() = Unit
        }
    } catch (_: Throwable) {
        null
    }
}

private fun installTokenInterface(view: WebView, pageUrl: () -> String?, bridge: DuskJsBridge): AndroidBridgeInstallation {
    val token = randomBridgeToken()
    val target = DuskTokenJsInterface(token, pageUrl, bridge)
    view.addJavascriptInterface(target, JS_INTERFACE_NAME)
    val script = tokenWrapperScript(token)
    runCatching {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return@runCatching
        WebViewCompat.addDocumentStartJavaScript(view, script, setOf("*"))
    }
    val handler = Handler(Looper.getMainLooper())
    return object : AndroidBridgeInstallation {
        override fun onMainFrameStarted() {
            view.evaluateJavascript(script, null)
            // 旧内核无文档起始脚本时导航提交会覆盖提前注入的脚本，短间隔重试直到提交完成。
            for (delay in longArrayOf(25L, 50L, 75L, 100L, 125L, 200L)) {
                handler.postDelayed({ view.evaluateJavascript(script, null) }, delay)
            }
        }

        override fun onMainFrameFinished() { view.evaluateJavascript(script, null) }
    }
}

/** 旧内核兜底通道：接口对所有框架可见，但只有主框架拿到随机 token。 */
internal class DuskTokenJsInterface(
    internal val token: String,
    private val pageUrl: () -> String?,
    private val bridge: DuskJsBridge,
) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun postMessage(token: String?, raw: String?) {
        if (raw == null || token == null || token != this.token) return
        val origin = Origin.parse(pageUrl().orEmpty()) ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            bridge.onMessage(origin, raw)
        } else {
            main.post { bridge.onMessage(origin, raw) }
        }
    }
}

internal fun tokenWrapperScript(token: String): String =
    "(function(){try{if(window.top!==window.self)return;var token='$token';" +
        "function wrap(){try{var native=window.DuskNative;" +
        "if(!native||typeof native.postMessage!=='function')return false;" +
        "if(native.__duskWrapped===true)return true;" +
        "var wrapper={postMessage:function(raw){try{native.postMessage(token,String(raw))}catch(e){}}};" +
        "wrapper.__duskWrapped=true;try{window.DuskNative=wrapper}catch(e){}" +
        "return window.DuskNative&&window.DuskNative.__duskWrapped===true}catch(e){return false}}" +
        "if(!wrap()){var attempts=0;var timer=setInterval(function(){if(wrap()||++attempts>100)clearInterval(timer)},10)}" +
        "}catch(e){}})();"

private fun randomBridgeToken(): String {
    val bytes = ByteArray(16)
    SecureRandom().nextBytes(bytes)
    return bytes.joinToString("") { "%02x".format(it) }
}

/** 宿主到页面的发送通道，统一以 dusk:message 事件投递。 */
internal class AndroidJsBridgeTransport(private val view: WebView) : DuskJsBridgeTransport {
    override fun send(message: WebMessage): Outcome<Unit> = try {
        val json = kotlinx.serialization.json.Json.encodeToString(WebMessage.serializer(), message)
        val literal = jsStringLiteral(json)
        view.evaluateJavascript(
            "(function(){try{var m=JSON.parse('$literal');window.dispatchEvent(new CustomEvent('dusk:message',{detail:m}));" +
                "if(window.DuskNative&&typeof window.DuskNative.onMessage==='function')window.DuskNative.onMessage(m);" +
                "}catch(e){}})()",
            null,
        )
        Outcome.Value(Unit)
    } catch (_: Throwable) {
        Outcome.Failure(DuskFailure("页面已销毁，无法发送消息", "bridge_offline"))
    }
}

internal fun jsStringLiteral(value: String): String = buildString {
    for (ch in value) {
        when (ch) {
            '\\' -> append("\\\\")
            '\'' -> append("\\'")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            '<' -> append("\\u003c")
            '>' -> append("\\u003e")
            '&' -> append("\\u0026")
            else -> append(ch)
        }
    }
}

/** JS 接口名称。 */
internal const val JS_INTERFACE_NAME: String = "DuskNative"

@Suppress("unused")
private fun unusedUriReference(uri: Uri) = uri
