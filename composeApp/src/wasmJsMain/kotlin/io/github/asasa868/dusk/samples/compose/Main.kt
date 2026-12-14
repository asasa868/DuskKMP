package io.github.asasa868.dusk.samples.compose

import androidx.compose.runtime.*
import androidx.compose.ui.window.ComposeViewport
import io.github.asasa868.dusk.core.system.BrowserHost
import kotlinx.browser.document
import kotlinx.coroutines.*

public fun main() {
    ComposeViewport(document.body!!) {
        val scope = rememberCoroutineScope()
        val owner = remember { BrowserHost(scope) }
        DisposableEffect(owner) {
            onDispose { scope.launch(start = CoroutineStart.UNDISPATCHED) { owner.close() } }
        }
        HostedApp(host = owner.host)
    }
}
