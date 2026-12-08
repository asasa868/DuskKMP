package onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.logging.Logging
import io.github.asasa868.dusk.logging.LoggingConfiguration
import io.github.asasa868.dusk.network.Network
import io.github.asasa868.dusk.network.NetworkConfiguration
import io.github.asasa868.dusk.network.NetworkException
import io.github.asasa868.dusk.state.CoroutineTask
import io.github.asasa868.dusk.state.LoadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
data class Profile(val id: String, val displayName: String)

/** 可直接替换空模板页面，窗口退出时关闭本页任务和框架自建客户端。 */
@Composable
fun App() {
    val scope = rememberCoroutineScope()
    var task by remember { mutableStateOf<CoroutineTask<String, Profile>?>(null) }
    LaunchedEffect(Unit) {
        val runtime = Dusk.create {
            install(Logging, LoggingConfiguration(enabled = true))
            install(Network, NetworkConfiguration(fixtureBaseUrl(), allowInsecureHttp = true))
        }
        val logger = runtime.service(Logging.key)
        var sequence = 0
        val loader = CoroutineTask<String, Profile>(this, execute = { scenario ->
            val id = "quickstart-" + ++sequence
            var outcome = "success"
            try {
                runtime.service(Network.key).get("/v1/profiles/demo?scenario=" + scenario, Profile.serializer(), id)
            } catch (cancelled: CancellationException) {
                outcome = "cancelled"
                throw cancelled
            } catch (failure: Throwable) {
                outcome = "failure"
                throw failure
            } finally {
                logger.info("quickstart", "请求结束", mapOf("correlationId" to id, "outcome" to outcome))
            }
        }, mapFailure = { (it as? NetworkException)?.failure ?: DuskFailure("加载失败") })
        task = loader
        try { awaitCancellation() }
        finally {
            task = null
            withContext(NonCancellable) { try { loader.close() } finally { runtime.close() } }
        }
    }
    val loader = task
    if (loader == null) { Text("正在创建服务"); return }
    val state by loader.state.collectAsState()
    MaterialTheme {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(when (val current = state) {
                LoadState.Idle -> "当前状态：初始"
                LoadState.Loading -> "当前状态：加载中"
                is LoadState.Success -> "当前状态：成功 " + current.value.displayName
                is LoadState.Failure -> "当前状态：失败 " + current.error.code
                LoadState.Cancelled -> "当前状态：已取消"
            })
            Button(onClick = { scope.launch { loader.start("success") } }) { Text("加载成功") }
            Button(onClick = { scope.launch { loader.start("failure") } }) { Text("请求失败") }
            Button(onClick = { scope.launch { loader.start("slow") } }) { Text("慢请求") }
            Button(onClick = { scope.launch { loader.cancel() } }) { Text("取消") }
        }
    }
}
