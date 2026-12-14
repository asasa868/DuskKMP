/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:20"
 * @version 0.1.0-alpha01
 * @description 在启动前绑定受控启动器和权限请求，首个就绪组合放开绘制。
 */
package io.github.asasa868.dusk.compose.activity

import android.app.Activity
import android.os.*
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import io.github.asasa868.dusk.core.system.*
import kotlinx.coroutines.*

public abstract class DuskComposeActivity : ComponentActivity() {
    private lateinit var events: AndroidAppEvents
    private val first = FirstFrame()
    protected open val destinations: Map<String, Class<out Activity>> get() = emptyMap()
    protected open val ready: Boolean get() = true
    protected open fun onSplashExit() {}
    @Composable protected abstract fun content()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        events = AndroidAppEvents(application) { it === this }
        val anchor = DuskComposeAnchor(AndroidPermissionRequester(this), AndroidPageLauncher(this, events, destinations))
        val view = window.decorView
        val bridges = DuskComposeBridges(anchor) { first.mark { view.invalidate() } }
        if (Build.VERSION.SDK_INT >= 31) splashScreen.setOnExitAnimationListener { splash ->
            try { onSplashExit() } finally { splash.remove() }
        }
        view.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!first.ready) return false
                view.viewTreeObserver.removeOnPreDrawListener(this)
                if (Build.VERSION.SDK_INT < 31) onSplashExit()
                return true
            }
        })
        setContent {
            CompositionLocalProvider(LocalDuskBridges provides bridges) { DuskAppHost(ready) { content() } }
        }
    }
    override fun onDestroy() {
        if (::events.isInitialized) runBlocking { events.close() }
        super.onDestroy()
    }
}
