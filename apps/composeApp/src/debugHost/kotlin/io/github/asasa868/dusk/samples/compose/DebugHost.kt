/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:11"
 * @version 0.1.0-alpha01
 * @description 桌面与网页调试宿主，使用真实网络验证地址切换、跨域限制、记录淘汰与迟装。
 */
package io.github.asasa868.dusk.samples.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.di.*
import io.github.asasa868.dusk.core.plugin.*
import io.github.asasa868.dusk.debug.DuskDebug
import io.github.asasa868.dusk.debug.panel.DuskDebugPanel
import io.github.asasa868.dusk.debug.plugin.*
import io.github.asasa868.dusk.network.*
import io.github.asasa868.dusk.network.http.*
import io.github.asasa868.dusk.state.flags.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*

@Composable
fun debugHostPanel(browser: Boolean, complete: () -> Unit): Boolean {
    var panel by remember { mutableStateOf<DuskDebug?>(null) }
    LaunchedEffect(Unit) {
        val host = DuskHost(ProcessRole.MAIN)
        val late = DuskHost(ProcessRole.MAIN)
        val base = "http://127.0.0.1:18891"
        val other = "http://127.0.0.1:18892"
        val flags = FeatureFlags(FeatureFlagSource { emptyMap() })
        val bindings = DuskDI().apply { put(BindingKey<String>("sample"), "demo") }
        suspend fun start(owner: DuskHost, first: Boolean) {
            val hooks = DuskNetworkDebugHooks()
            val builder = NetworkBuilder(NetworkConfiguration(baseUrl = base, allowInsecureHttp = true,
                clientFactory = DuskDebugBaseUrlCallFactory({ panel?.baseUrl?.value }, base)))
            builder.observerFactory = hooks.observerFactory
            owner.initialize(plan = PluginPlan().apply {
                if (first) install(Network, builder.build())
                install(DebugPlugin, DebugConfig(enabled = true, build = DebugBuild.DEBUG,
                    allowedBaseUrls = setOf(base, other), networkHooks = hooks, host = owner,
                    recordCapacity = 2, di = bindings, flags = flags))
                if (!first) install(Network, builder.build())
            })
        }
        try {
            start(host, false)
            val debug = host.service(DebugPlugin.key).debug
            panel = debug
            val network = host.service(Network.key)
            suspend fun port() = network.get("/fixture/debug/host", JsonElement.serializer()).jsonObject.getValue("port").jsonPrimitive.int
            check(debug.captureActive && debug.diBindings().single().name == "sample")
            debug.overrideFlag("demo", "yes")
            check(flags.string("demo") == "yes")
            check(port() == 18891 && debug.setBaseUrl(other) is Outcome.Value && port() == 18892)
            debug.clearBaseUrl()
            check(port() == 18891)
            if (browser) {
                try {
                    network.get("/fixture/debug/no-cors", JsonElement.serializer())
                    error("浏览器应拒绝跨域读取")
                } catch (_: NetworkException) { println("DuskM8 cors=blocked") }
            }
            network.get("/fixture/debug/text?token=hidden", JsonElement.serializer())
            val records = withTimeout(5000) { debug.records().first { it.lastOrNull()?.url?.contains("/text") == true } }
            check(records.size == 2 && records.first().id > 1 && "hidden" !in records.last().url)
            check("fixture-token-value" !in debug.exportDiagnostics())
            start(late, true)
            val delayed = late.service(DebugPlugin.key).debug
            delayed.captureActive = true
            check(delayed.lateInstall && !delayed.captureActive && delayed.records().value.isEmpty())
            late.close()
            withFrameNanos { }
            delay(600)
            println("DuskM8 panel=true ring=2 late=blocked ports=18891,18892,18891 export=clean")
            complete()
            awaitCancellation()
        } finally {
            withContext(NonCancellable) { late.close(); host.close() }
        }
    }
    panel?.let { MaterialTheme { DuskDebugPanel(it) } }
    return true
}
