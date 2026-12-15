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
        if (kotlinx.browser.window.location.search == "?media") {
            MediaJourney(io.github.asasa868.dusk.core.system.BrowserPermissionRequester(), "http://127.0.0.1:18953",
                { movieUrl(io.github.asasa868.dusk.core.file.BrowserFileAccess.blob(it)) }, ::releaseUrl) {}
        } else if (kotlinx.browser.window.location.search == "?journey") {
            HostJourney { println("DuskM4 " + it) }
        } else HostedApp(host = owner.host)
    }
}
