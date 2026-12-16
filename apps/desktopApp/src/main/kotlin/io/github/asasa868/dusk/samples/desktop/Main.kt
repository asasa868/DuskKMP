package io.github.asasa868.dusk.samples.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import io.github.asasa868.dusk.core.system.DesktopHost
import io.github.asasa868.dusk.samples.compose.HostedApp
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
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
            if (args.firstOrNull() == "--m9") {
                while (!window.isShowing) withFrameNanos { }
                withFrameNanos { }
                val sample = io.github.asasa868.dusk.benchmark.profile.StartupScenario {
                    java.lang.management.ManagementFactory.getRuntimeMXBean().uptime.toDouble()
                }.measureColdStart()
                println("M9_START " + sample.elapsedMs)
                val directory = java.io.File(args[1])
                val location = io.github.asasa868.dusk.storage.plugin.desktopStorage(directory)
                val report = io.github.asasa868.dusk.benchmark.storage.StoreBenchmark.measure("SQLite", location)
                println("M9_STORE " + report)
                window.dispatchEvent(java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_CLOSING))
                return@LaunchedEffect
            }
            val controller = navigation.controller()
            navigation.attach(controller)
            if (config.routers.handleArguments(args)) {
                val result = platformBiometric().authenticate(Prompt("验证"))
                println("DuskM3 desktop depth=" + controller.stack.value.size + " biometric=" + result)
            }
        }
        if ("--m8" in args || "--debug-panel" in args) {
            val mounted = io.github.asasa868.dusk.samples.compose.debugHostPanel(false) {
                if ("--m8" in args) {
                    println("DuskM8 window visible=" + window.isShowing)
                    window.dispatchEvent(java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_CLOSING))
                }
            }
            if (mounted) return@Window
        }
        if ("--m7" in args) {
            var probeDone by remember { mutableStateOf(false) }
            var journeyDone by remember { mutableStateOf(false) }
            LaunchedEffect(window) {
                try {
                    while (!window.isShowing) kotlinx.coroutines.delay(50)
                    println("DuskM7 window visible=" + window.isShowing + " pid=" + ProcessHandle.current().pid())
                    io.github.asasa868.dusk.samples.compose.m7HostJourney({ println(it) }, null)
                    val host = io.github.asasa868.dusk.push.platform.DesktopPushHost()
                    val tray = host.trayAvailable()
                    val message = io.github.asasa868.dusk.push.event.DuskPushMessage(
                        "desktop-real", title = "M7 桌面推送", body = "托盘通知", clickUri = "dusk://push/tray")
                    val notify = host.showNotification(message) { uri ->
                        println("DuskM7 real desktop trayClick=" + uri)
                    }
                    var connectionText = "fixture_unavailable"
                    val base = "http://127.0.0.1:18891"
                    try {
                        val enqueue = (java.net.URL(base + "/fixture/push/enqueue").openConnection() as java.net.HttpURLConnection).apply {
                            requestMethod = "POST"; doOutput = true; connectTimeout = 2000; readTimeout = 3000
                            setRequestProperty("Content-Type", "application/json")
                        }
                        enqueue.outputStream.use { it.write("{\"title\":\"M7\",\"body\":\"desktop\",\"clickUri\":\"dusk://push/stream\"}".toByteArray()) }
                        enqueue.responseCode
                        enqueue.disconnect()
                        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
                        val adapter = io.github.asasa868.dusk.push.platform.DesktopPushConnection(
                            "desktop-real", base + "/fixture/push/stream", scope)
                        try {
                            adapter.register()
                            val received = kotlinx.coroutines.withTimeoutOrNull(4000) { adapter.messages.first() }
                            connectionText = if (received != null) "1" else "0"
                        } finally {
                            adapter.unregister()
                            scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
                        }
                    } catch (_: Throwable) {
                        connectionText = "fixture_unavailable"
                    }
                    println("DuskM7 real desktop tray=$tray notification=" + notify + " connection=$connectionText")
                } finally {
                    journeyDone = true
                }
            }
            io.github.asasa868.dusk.samples.compose.M7H5Probe(log = { println(it) }, onComplete = { probeDone = true })
            LaunchedEffect(probeDone, journeyDone) {
                if (probeDone && journeyDone) {
                    println("DuskM7 complete")
                    window.dispatchEvent(java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_CLOSING))
                }
            }
        } else if ("--media" in args) {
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
        } else MaterialTheme {
            val fixture = "--reader-fixture" in args
            io.github.asasa868.dusk.samples.compose.SampleApp(
                readerBase = if (fixture) "http://127.0.0.1:18909/" else "https://www.wanandroid.com/",
                initialReader = fixture || "--reader" in args,
            ) { HostedApp() }
        }
    }
}
