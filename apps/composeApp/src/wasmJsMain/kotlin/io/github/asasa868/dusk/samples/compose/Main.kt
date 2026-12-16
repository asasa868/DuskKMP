package io.github.asasa868.dusk.samples.compose

import androidx.compose.runtime.*
import androidx.compose.ui.window.ComposeViewport
import io.github.asasa868.dusk.core.system.BrowserHost
import kotlinx.browser.document
import kotlinx.coroutines.*
import io.github.asasa868.dusk.auth.DuskAuth
import io.github.asasa868.dusk.auth.biometric.*
import io.github.asasa868.dusk.auth.credential.platformCredentials
import io.github.asasa868.dusk.auth.model.*
import io.github.asasa868.dusk.navigation.*
import io.github.asasa868.dusk.navigation.config.DuskNavigationConfig
import io.github.asasa868.dusk.navigation.deeplink.*
import io.github.asasa868.dusk.navigation.route.DuskRoute

private fun movieUrl(blob: JsAny): String = js("URL.createObjectURL(blob)")
private fun releaseUrl(url: String): Unit = js("URL.revokeObjectURL(url)")
public fun main() {
    ComposeViewport(document.body!!) {
        val phase = kotlinx.browser.window.location.search
        if (phase == "?m9") {
            LaunchedEffect(Unit) {
                withFrameNanos { }
                withFrameNanos { }
                val sample = io.github.asasa868.dusk.benchmark.profile.StartupScenario {
                    kotlinx.browser.window.performance.now()
                }.measureColdStart()
                val location = io.github.asasa868.dusk.storage.plugin.browserStorage("m9_benchmark")
                val report = io.github.asasa868.dusk.benchmark.storage.StoreBenchmark.measure("IndexedDB", location)
                document.body!!.setAttribute("data-m9-start", sample.elapsedMs.toString())
                document.body!!.setAttribute("data-m9-store", report.toString())
            }
        }
        if ((phase == "?m8" || phase == "?debug-panel") && debugHostPanel(true) {}) return@ComposeViewport
        if (phase == "?work-save" || phase == "?work-restore") {
            LaunchedEffect(phase) {
                val monitor = io.github.asasa868.dusk.core.system.BrowserNetworkMonitor()
                monitor.start()
                try {
                    workJourney(io.github.asasa868.dusk.storage.plugin.browserStorage("journey"),
                        monitor.isConnected, phase == "?work-save")
                } finally { monitor.stop() }
            }
            return@ComposeViewport
        }
        val scope = rememberCoroutineScope()
        val owner = remember { BrowserHost(scope) }
        val config = remember { DuskNavigationConfig(links = listOf(DuskDeepLink("dusk://home") { DuskRoute.Home })) }
        val navigation = remember { DuskNavigation(scope, config) }
        DisposableEffect(owner) {
            val controller = navigation.controller()
            navigation.attach(controller)
            val history = config.routers.bindHistory()
            scope.launch {
                val auth = DuskAuth(platformCredentials())
                try {
                    val status = auth.availability(CredentialType.PASSKEY)
                    val result = platformBiometric().authenticate(Prompt("验证"))
                    println("DuskM3 browser depth=" + controller.stack.value.size + " passkey=" + status.kind + " biometric=" + result)
                } finally { auth.close() }
            }
            onDispose { scope.launch(start = CoroutineStart.UNDISPATCHED) { history.close(); navigation.close(); owner.close() } }
        }
        if (kotlinx.browser.window.location.search == "?m7") {
            var probeDone by remember { mutableStateOf(false) }
            var journeyDone by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                try {
                    io.github.asasa868.dusk.samples.compose.m7HostJourney({ println(it) }, null)
                    val sw = io.github.asasa868.dusk.push.platform.BrowserPush.registerServiceWorker()
                    val describe = io.github.asasa868.dusk.push.platform.BrowserPush.describe()
                    val opener = io.github.asasa868.dusk.webview.tabs.DuskCustomTabs(
                        policy = io.github.asasa868.dusk.webview.core.DuskWebViewPolicy(allowedSchemes = setOf("https")),
                    )
                    val noGesture = opener.open("https://example.com")
                    val noGestureCode = when (noGesture) {
                        is io.github.asasa868.dusk.core.Outcome.Failure -> noGesture.failure.code
                        is io.github.asasa868.dusk.core.Outcome.Unsupported -> noGesture.reason
                        else -> "opened"
                    }
                    println("DuskM7 real web externalNoGesture=" + noGestureCode)
                    val adapter = io.github.asasa868.dusk.push.platform.BrowserPushAdapter(
                        id = "browser-real",
                        workerUrl = "/service-worker.js",
                        backendUrl = "http://127.0.0.1:18891/fixture/push/subscribe",
                        applicationServerKey = "BEl62iUYgUivxIkv69yViEuiBIa-Ib9-SkvMeAtA3LFgDzkrxZJjSgSnfckjBJuBkr3qBUYIHBQFLXO4x0tsm8U",
                    )
                    var realPush = "unknown"
                    try {
                        adapter.register()
                        realPush = "registered"
                    } catch (error: Throwable) {
                        realPush = "failed:" + (error.message ?: "unknown")
                    }
                    val outcome = adapter.lastOutcome?.toString() ?: "none"
                    adapter.unregister()
                    println("DuskM7 real web sw=" + sw + " describe=" + describe + " push=" + realPush + " outcome=" + outcome)
                } finally {
                    journeyDone = true
                }
            }
            io.github.asasa868.dusk.samples.compose.M7H5Probe(log = { println(it) }, onComplete = { probeDone = true })
            LaunchedEffect(probeDone, journeyDone) {
                if (probeDone && journeyDone) println("DuskM7 complete")
            }
            return@ComposeViewport
        }
        if (kotlinx.browser.window.location.search == "?media") {
            MediaJourney(io.github.asasa868.dusk.core.system.BrowserPermissionRequester(), "http://127.0.0.1:18953",
                { movieUrl(io.github.asasa868.dusk.core.file.BrowserFileAccess.blob(it)) }, ::releaseUrl) {}
        } else if (kotlinx.browser.window.location.search == "?journey") {
            HostJourney { println("DuskM4 " + it) }
        } else SampleApp(
            readerBase = if (phase == "?reader-fixture") "http://127.0.0.1:18909/" else "https://www.wanandroid.com/",
            initialReader = phase == "?reader-fixture" || phase == "?reader",
        ) { HostedApp() }
    }
}
