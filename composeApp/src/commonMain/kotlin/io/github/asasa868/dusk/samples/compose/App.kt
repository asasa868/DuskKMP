package io.github.asasa868.dusk.samples.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.asasa868.dusk.state.LoadState
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import io.github.asasa868.dusk.core.plugin.*
import io.github.asasa868.dusk.logging.Logging
import io.github.asasa868.dusk.logging.LoggingConfiguration
import io.github.asasa868.dusk.logging.DuskTelemetry
import io.github.asasa868.dusk.logging.Telemetry
import io.github.asasa868.dusk.logging.TelemetryConfiguration
import io.github.asasa868.dusk.logging.TelemetryEvent
import io.github.asasa868.dusk.logging.TelemetrySink
import io.github.asasa868.dusk.network.Network
import io.github.asasa868.dusk.network.NetworkConfiguration

@Composable
public fun App(baseUrl: String = defaultFixtureBaseUrl()) {
    HostedApp(baseUrl = baseUrl)
}

/** 宿主绑定页面作用域，恢复请求次数，不恢复任务与授权。 */
@Composable
public fun HostedApp(
    baseUrl: String = defaultFixtureBaseUrl(), host: DuskHost? = null,
    attempts: Int = 0, saveAttempts: (Int) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var presenter by remember { mutableStateOf<DemoPresenter?>(null) }
    var telemetry by remember { mutableStateOf<DuskTelemetry?>(null) }
    var telemetryConsent by remember { mutableStateOf(false) }
    var telemetryEventCount by remember { mutableStateOf(0) }
    var latestTelemetryEvent by remember { mutableStateOf("尚无事件") }
    LaunchedEffect(baseUrl) {
        telemetryConsent = false
        telemetryEventCount = 0
        latestTelemetryEvent = "尚无事件"
        val owner = host ?: DuskHost(ProcessRole.MAIN)
        val runtime = owner.initialize(plan = PluginPlan().apply {
            install(Logging, LoggingConfiguration(enabled = true))
            install(Network, NetworkConfiguration(baseUrl, allowInsecureHttp = true))
            install(Telemetry, TelemetryConfiguration(
                consent = false,
                sink = PreviewTelemetrySink { event ->
                    telemetryEventCount += 1
                    latestTelemetryEvent = event.name
                },
            ))
        })
        val telemetryService = runtime.service(Telemetry.key)
        telemetry = telemetryService
        val controller = DemoPresenter(this, ProfileRepository(runtime.service(Network.key), runtime.service(Logging.key)), attempts)
        presenter = controller
        try { awaitCancellation() }
        finally {
            presenter = null
            telemetry = null
            telemetryConsent = false
            withContext(NonCancellable) {
                try { controller.close() } finally { owner.close() }
            }
        }
    }
    val controller = presenter
    if (controller == null) {
        Text("正在创建示例服务")
        return
    }
    val state by controller.state.collectAsState()
    LaunchedEffect(state.attempts) { saveAttempts(state.attempts) }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("DuskKMP 真实网络示例", style = MaterialTheme.typography.headlineMedium)
                Text("共享网络、状态与日志驱动安卓、桌面和浏览器；苹果端仍暂停验证。")
                Text("当前状态：${stateLabel(state.request)}")
                Text("请求次数：${state.attempts}")

                when (val request = state.request) {
                    is LoadState.Success -> {
                        Text(request.value.displayName, style = MaterialTheme.typography.titleLarge)
                        Text("档案编号：" + request.value.id)
                    }
                    is LoadState.Failure -> Text(request.error.message)
                    else -> Unit
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { controller.dispatch(DemoAction.Load) } }) {
                        Text("加载成功")
                    }
                    Button(onClick = { scope.launch { controller.dispatch(DemoAction.Fail) } }) {
                        Text("请求失败")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch { controller.dispatch(DemoAction.Retry) } }) {
                        Text("重试")
                    }
                    OutlinedButton(onClick = { scope.launch { controller.dispatch(DemoAction.Slow) } }) {
                        Text("慢请求")
                    }
                    OutlinedButton(onClick = { scope.launch { controller.dispatch(DemoAction.Cancel) } }) {
                        Text("取消")
                    }
                }
                Text("匿名遥测示例", style = MaterialTheme.typography.titleMedium)
                Text("默认关闭。开启后，按钮只记录固定的示例事件到本地内存，不读取请求、档案或设备信息。")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (telemetryConsent) "已同意记录示例事件" else "示例事件记录已关闭")
                    Switch(
                        checked = telemetryConsent,
                        onCheckedChange = { granted ->
                            scope.launch {
                                telemetry?.setConsent(granted)
                                telemetryConsent = telemetry?.hasConsent == true
                            }
                        },
                    )
                }
                Button(
                    enabled = telemetry?.hasConsent == true,
                    onClick = {
                        scope.launch {
                            telemetry?.track("demo.sample_event", mapOf("action" to "button_press"))
                        }
                    },
                ) {
                    Text("记录匿名示例事件")
                }
                Text("本次会话记录数：$telemetryEventCount；最近事件：$latestTelemetryEvent")
                Spacer(Modifier.height(8.dp))
                Text("数据来自可控测试服务，请先启动示例服务；日志仅记录编号、耗时与结果类别。")
            }
        }
    }
}

private fun stateLabel(state: LoadState<Profile>): String = when (state) {
    LoadState.Idle -> "初始"
    LoadState.Loading -> "加载中"
    is LoadState.Success -> "成功"
    is LoadState.Failure -> "失败"
    LoadState.Cancelled -> "已取消"
}

private class PreviewTelemetrySink(private val onEvent: (TelemetryEvent) -> Unit) : TelemetrySink {
    override fun emit(event: TelemetryEvent) {
        onEvent(event)
    }

    override suspend fun close() = Unit
}
