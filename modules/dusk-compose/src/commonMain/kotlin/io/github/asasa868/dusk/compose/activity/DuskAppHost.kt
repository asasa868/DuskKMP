/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:20"
 * @version 0.1.0-alpha01
 * @description 按窗口安全区放置内容，未就绪时不创建页面。
 */
package io.github.asasa868.dusk.compose.activity

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import io.github.asasa868.dusk.compose.overlay.*
import io.github.asasa868.dusk.core.system.*

public data class DuskComposeAnchor(public val permissions: PermissionRequester, public val pages: PageLauncher)
public data class DuskComposeBridges(public val anchor: DuskComposeAnchor, public val onReady: () -> Unit)
public val LocalDuskBridges: ProvidableCompositionLocal<DuskComposeBridges?> = staticCompositionLocalOf { null }
public val SystemBarInsets: WindowInsets @Composable get() = WindowInsets.safeDrawing

internal class FirstFrame {
    var ready = false
        private set
    fun mark(callback: () -> Unit) {
        if (ready) return
        ready = true
        callback()
    }
}

@Composable public fun DuskAppHost(ready: Boolean, content: @Composable () -> Unit) {
    val feedback = rememberFeedback()
    val bridges = LocalDuskBridges.current
    val first = remember(bridges) { FirstFrame() }
    if (ready) {
        CompositionLocalProvider(LocalFeedback provides feedback) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(SystemBarInsets)) { content() }
        }
        SideEffect { first.mark { bridges?.onReady?.invoke() } }
    }
}
