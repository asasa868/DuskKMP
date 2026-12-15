/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 13:00"
 * @version 0.1.0-alpha01
 * @description 调试用网页容器活动，承载真实 WebView 与桥，记录加载、崩溃与重建事件。
 */
package io.github.asasa868.dusk.samples.android

import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.asasa868.dusk.compose.activity.DuskComposeActivity
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.webview.bridge.DuskJsBridge
import io.github.asasa868.dusk.webview.bridge.Origin
import io.github.asasa868.dusk.webview.bridge.WebMessage
import io.github.asasa868.dusk.webview.core.DuskSafeWebView
import io.github.asasa868.dusk.webview.core.DuskWebViewHooks
import io.github.asasa868.dusk.webview.core.DuskWebViewPolicy
import io.github.asasa868.dusk.webview.core.WebViewCallbacks
import java.util.concurrent.CopyOnWriteArrayList

class M7WebActivity : DuskComposeActivity() {
    companion object {
        val events = CopyOnWriteArrayList<String>()
        val received = CopyOnWriteArrayList<String>()
        fun reset() { events.clear(); received.clear() }
    }

    @Composable override fun content() {
        val url = intent.getStringExtra("url") ?: "http://10.0.2.2:18891/fixture/web/view"
        val holder = remember { arrayOfNulls<DuskJsBridge>(1) }
        val bridge = remember {
            DuskJsBridge(
                allowedOrigins = setOfNotNull(Origin.parse(url)),
                handlers = mapOf("ping" to { message ->
                    received.add(message.payload.orEmpty())
                    holder[0]?.send(WebMessage("ack", message.payload))
                    "ok"
                }),
            ).also { holder[0] = it }
        }
        val policy = remember { DuskWebViewPolicy(timeoutSeconds = 15) }
        val hooks = remember {
            DuskWebViewHooks(chooser = { Outcome.Unsupported("webview.file", "debug_activity_no_picker") })
        }
        val callbacks = remember {
            WebViewCallbacks(
                onPageStarted = { events.add("started"); Log.i("DuskM7", "web started=$it") },
                onPageFinished = { events.add("finished"); Log.i("DuskM7", "web finished=$it") },
                onCrash = { events.add("crash"); Log.i("DuskM7", "web crash") },
                onError = { events.add("error:" + it); Log.i("DuskM7", "web error=$it") },
                onTimeout = { events.add("timeout"); Log.i("DuskM7", "web timeout") },
                onBlocked = { events.add("blocked:" + it); Log.i("DuskM7", "web blocked=$it") },
                onEmbeddingUnavailable = { events.add("embedding:" + it.state) },
            )
        }
        DuskSafeWebView(
            url = url,
            policy = policy,
            hooks = hooks,
            modifier = Modifier.fillMaxSize(),
            bridge = bridge,
            callbacks = callbacks,
        )
    }
}
