package io.github.asasa868.dusk.samples.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import io.github.asasa868.dusk.core.system.DesktopHost
import io.github.asasa868.dusk.samples.compose.HostedApp
import kotlinx.coroutines.launch

fun main() = application {
    val scope = rememberCoroutineScope()
    val owner = remember { DesktopHost(scope) }
    Window(onCloseRequest = {
        scope.launch {
            owner.close()
            println("DuskKMP 窗口关闭 " + owner.host.initializationSnapshot().phase)
            exitApplication()
        }
    }, title = "DuskKMP") {
        // 窗口由 Compose 释放，宿主只登记生命周期监听。
        LaunchedEffect(window) { owner.attach(window) }
        MaterialTheme { HostedApp(host = owner.host) }
    }
}
