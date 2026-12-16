/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 阅读消费者独立宿主，持有真实网络、会话、设置与历史的生命周期。
 */
package io.github.asasa868.dusk.samples.compose.reader

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.core.DuskRuntime
import io.github.asasa868.dusk.core.KeyValueStore
import io.github.asasa868.dusk.network.Network
import io.github.asasa868.dusk.network.NetworkConfiguration
import io.github.asasa868.dusk.samples.compose.appearanceStore
import io.github.asasa868.dusk.storage.plugin.StoragePlugin
import io.ktor.client.plugins.cookies.HttpCookies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 独立阅读入口；网页宿主应传入允许跨域的服务或同源代理地址。
 * 会话凭据由客户端或浏览器管理，不写入阅读设置；退出页面释放客户端。
 */
@Composable
public fun ReaderApp(baseUrl: String = "https://www.wanandroid.com/", allowInsecureHttp: Boolean = false) {
    val location = appearanceStore()
    var controller by remember(baseUrl) { mutableStateOf<ReaderPresenter?>(null) }
    var store by remember(baseUrl) { mutableStateOf<KeyValueStore?>(null) }
    var startupError by remember(baseUrl) { mutableStateOf<String?>(null) }
    var restart by remember { mutableStateOf(0) }
    var dark by remember(baseUrl) { mutableStateOf(false) }
    var preferenceError by remember(baseUrl) { mutableStateOf<String?>(null) }
    LaunchedEffect(baseUrl, allowInsecureHttp, restart) {
        var runtime: DuskRuntime? = null
        var presenter: ReaderPresenter? = null
        startupError = null
        try {
            val owner = Dusk.create {
                install(Network, NetworkConfiguration(baseUrl, allowInsecureHttp = allowInsecureHttp, configureClient = {
                    install(HttpCookies)
                    // 业务登录依赖同一来源的会话，禁止重定向把写入带往其他来源。
                    followRedirects = false
                }))
                install(StoragePlugin, location)
            }
            runtime = owner
            val preferences = owner.service(StoragePlugin.key).store("reader")
            val reader = ReaderPresenter(this, WanGateway(owner.service(Network.key)))
            presenter = reader
            try {
                dark = preferences.get("dark") == "true"
                val saved = preferences.get("history")
                if (saved != null) {
                    val rows = Json.parseToJsonElement(saved) as? JsonArray ?: error("历史格式错误")
                    reader.restoreHistory(rows.mapNotNull { element ->
                        (element as? JsonObject)?.let { ReadingRecord(it.text("title"), it.text("link")) }
                    })
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { reader.notify("无法恢复部分阅读设置与历史") }
            controller = reader
            store = preferences
            launch {
                reader.state.map { it.history }.distinctUntilChanged().collect { records ->
                    try {
                        preferences.put("history", JsonArray(records.map { record -> JsonObject(mapOf(
                            "title" to JsonPrimitive(record.title), "link" to JsonPrimitive(record.link),
                        )) }).toString())
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { reader.notify("历史保存失败，本次记录仅保留在当前会话") }
                }
            }
            awaitCancellation()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { startupError = "阅读服务初始化失败，请检查服务地址与存储权限" }
        finally {
            controller = null
            store = null
            withContext(NonCancellable) {
                try { presenter?.close() } finally {
                    try { runtime?.close() } catch (_: Exception) { startupError = "阅读服务资源释放失败" }
                }
            }
        }
    }
    LaunchedEffect(dark, store) {
        val preferences = store ?: return@LaunchedEffect
        try { preferences.put("dark", dark.toString()); preferenceError = null }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { preferenceError = "主题设置保存失败" }
    }
    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            val reader = controller
            if (reader == null) {
                Column {
                    Text(startupError ?: "正在打开暮光阅读")
                    if (startupError != null) Button(onClick = { restart++ }) { Text("重试") }
                }
            } else {
                val state by reader.state.collectAsState()
                ReaderScreen(reader, state, dark, { dark = it }, preferenceError)
            }
        }
    }
}
