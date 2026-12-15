package io.github.asasa868.dusk.samples.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import io.github.asasa868.dusk.core.system.DesktopHost
import io.github.asasa868.dusk.samples.compose.HostedApp
import kotlinx.coroutines.launch
import io.github.asasa868.dusk.auth.biometric.*
import io.github.asasa868.dusk.navigation.*
import io.github.asasa868.dusk.navigation.config.DuskNavigationConfig
import io.github.asasa868.dusk.navigation.deeplink.*
import io.github.asasa868.dusk.navigation.route.DuskRoute

fun main(args: Array<String>) = application {
    if (args.firstOrNull()?.startsWith("--work-") == true) {
        LaunchedEffect(Unit) {
            try {
                val save = args.first() == "--work-save"
                val dir = java.io.File(args[1])
                println("DuskM6 pid=" + ProcessHandle.current().pid())
                io.github.asasa868.dusk.samples.compose.workJourney(
                    io.github.asasa868.dusk.storage.plugin.desktopStorage(dir),
                    kotlinx.coroutines.flow.MutableStateFlow(!save), save,
                )
            } finally { exitApplication() }
        }
        return@application
    }
    val scope = rememberCoroutineScope()
    val owner = remember { DesktopHost(scope) }
    val config = remember { DuskNavigationConfig(links = listOf(DuskDeepLink("dusk://home") { DuskRoute.Home })) }
    val navigation = remember { DuskNavigation(scope, config) }
    Window(onCloseRequest = {
        scope.launch {
            navigation.close()
            owner.close()
            println("DuskKMP 窗口关闭 " + owner.host.initializationSnapshot().phase)
            exitApplication()
        }
    }, title = "DuskKMP") {
        // 窗口由 Compose 释放，宿主只登记生命周期监听。
        LaunchedEffect(window) {
            owner.attach(window)
            val controller = navigation.controller()
            navigation.attach(controller)
            if (config.routers.handleArguments(args)) {
                val result = platformBiometric().authenticate(Prompt("验证"))
                println("DuskM3 desktop depth=" + controller.stack.value.size + " biometric=" + result)
            }
        }
        if ("--media" in args) {
            io.github.asasa868.dusk.samples.compose.MediaJourney(
                io.github.asasa868.dusk.core.system.DesktopPermissionRequester(window) {}, null,
                { (it.requireHandle() as java.io.File).toURI().toString() }, {},
            ) { window.dispatchEvent(java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_CLOSING)) }
        } else if ("--journey" in args) {
            LaunchedEffect(window) {
                while (!window.isShowing) kotlinx.coroutines.delay(50)
                println("DuskM4 visible=" + window.isShowing + " focus=" + window.isFocused)
            }
            io.github.asasa868.dusk.samples.compose.HostJourney { event ->
                println("DuskM4 " + event)
                when (event) {
                    "theme rtl light callback" -> window.setSize(1100, 760)
                    "wide" -> window.setSize(550, 760)
                    "complete" -> window.dispatchEvent(java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_CLOSING))
                }
            }
        } else MaterialTheme { HostedApp(host = owner.host) }
    }
}
