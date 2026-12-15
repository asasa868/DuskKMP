/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 16:05"
 * @version 0.1.0-alpha01
 * @description 调试构建专用面板活动，展示初始化快照、依赖注入绑定、网络记录与本地数据。
 */
package io.github.asasa868.dusk.samples.android

import android.os.Bundle
import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.asasa868.dusk.compose.activity.DuskComposeActivity
import io.github.asasa868.dusk.compose.theme.DuskAppTheme
import io.github.asasa868.dusk.core.di.BindingKey
import io.github.asasa868.dusk.core.di.DuskDI
import io.github.asasa868.dusk.core.plugin.DuskHost
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.ProcessRole
import io.github.asasa868.dusk.debug.DuskDebug
import io.github.asasa868.dusk.debug.panel.DuskDebugPanel
import io.github.asasa868.dusk.debug.plugin.DebugBuild
import io.github.asasa868.dusk.debug.plugin.DebugConfig
import io.github.asasa868.dusk.debug.plugin.DebugPlugin
import io.github.asasa868.dusk.network.Network
import io.github.asasa868.dusk.network.NetworkConfiguration
import io.github.asasa868.dusk.network.http.DuskDebugBaseUrlCallFactory
import io.github.asasa868.dusk.network.http.DuskNetworkDebugHooks
import io.github.asasa868.dusk.network.http.NetworkBuilder
import io.github.asasa868.dusk.state.flags.FeatureFlagSource
import io.github.asasa868.dusk.state.flags.FeatureFlags
import io.github.asasa868.dusk.storage.plugin.StorageRuntime
import io.github.asasa868.dusk.storage.plugin.androidStorage
import io.ktor.client.request.header
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement

/** 仅在 debug 变体存在的真实 Compose 调试面板入口。 */
class M8DebugActivity : DuskComposeActivity() {
    companion object {
        @Volatile
        var mounted: Boolean = false
        fun reset() { mounted = false }
    }

    private var host: DuskHost? = null
    private var storage: StorageRuntime? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mounted = false
    }

    @Composable
    override fun content() {
        var debug by remember { mutableStateOf<DuskDebug?>(null) }
        LaunchedEffect(Unit) {
            val hooks = DuskNetworkDebugHooks()
            val createdHost = DuskHost(ProcessRole.MAIN)
            val createdStorage = StorageRuntime(androidStorage(this@M8DebugActivity))
            val store = createdStorage.store("m8demo")
            store.writeAll(mapOf(
                "auth_token" to "activity-secret",
                "profile" to "visible",
                "blob" to "a\u0000b",
            ))
            val di = DuskDI()
            di.put(BindingKey<String>("demo", "root", "debug"), "bound")
            val flags = FeatureFlags(FeatureFlagSource { emptyMap() }, builtIn = mapOf("debug.demo" to "off"))
            val holder = arrayOfNulls<DuskDebug>(1)
            val base = "http://10.0.2.2:18891"
            val builder = NetworkBuilder(NetworkConfiguration(
                baseUrl = base,
                allowInsecureHttp = true,
                clientFactory = DuskDebugBaseUrlCallFactory({ holder[0]?.baseUrl?.value }, base),
            ))
            builder.observerFactory = hooks.observerFactory
            val plan = PluginPlan().apply {
                install(DebugPlugin, DebugConfig(
                    enabled = true,
                    build = DebugBuild.DEBUG,
                    networkHooks = hooks,
                    storage = createdStorage,
                    di = di,
                    flags = flags,
                    host = createdHost,
                    allowedBaseUrls = setOf("http://10.0.2.2:18891", "http://10.0.2.2:18892"),
                ))
                install(Network, builder.build())
            }
            val runtime = createdHost.initialize(plan = plan)
            val service = runtime.service(DebugPlugin.key).debug
            holder[0] = service
            host = createdHost
            storage = createdStorage
            runCatching {
                runtime.service(Network.key).get("/fixture/debug/text", JsonElement.serializer()) {
                    header("Authorization", "Bearer activity-secret")
                }
            }
            debug = service
            mounted = true
            Log.i("DuskM8", "panel mounted=true available=${service.available}")
        }
        val current = debug
        if (current == null) {
            Box(Modifier.fillMaxSize()) { Text("加载调试面板") }
        } else {
            DuskAppTheme { DuskDebugPanel(current) }
        }
    }

    override fun onDestroy() {
        runBlocking {
            runCatching { host?.close() }
            runCatching { storage?.close() }
        }
        host = null
        storage = null
        super.onDestroy()
    }
}
