package consumer

import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.core.DuskInitializationException
import io.github.asasa868.dusk.core.InitializationStage
import io.github.asasa868.dusk.logging.LogEvent
import io.github.asasa868.dusk.logging.LogSink
import io.github.asasa868.dusk.logging.Logging
import io.github.asasa868.dusk.logging.LoggingConfiguration
import io.github.asasa868.dusk.network.Network
import io.github.asasa868.dusk.network.NetworkConfiguration
import io.github.asasa868.dusk.state.CoroutineTask
import io.github.asasa868.dusk.state.LoadState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable

@Serializable
data class Profile(val id: String, val displayName: String)

/** 逐模块接入并安装关闭的日志，验证显式关闭不会调用借用输出端。 */
fun main() = runBlocking {
    coroutineScope {
        val invalid = runCatching {
            Dusk.create { install(Network, NetworkConfiguration("http://127.0.0.1:18891")) }
        }.exceptionOrNull()
        check(invalid is DuskInitializationException && invalid.stage == InitializationStage.CONFIGURATION && invalid.pluginName == "network") {
            "per-module 配置阶段：错误未定位到网络模块"
        }
        println("PER_MODULE_INVALID_CONFIGURATION_OK network CONFIGURATION")
        var events = 0
        val sink = object : LogSink {
            override fun emit(event: LogEvent) { events++ }
            override suspend fun close() { error("借用输出端不能被框架关闭") }
        }
        val runtime = Dusk.create {
            install(Logging, LoggingConfiguration(enabled = false, sink = sink))
            install(Network, NetworkConfiguration("http://127.0.0.1:18891", allowInsecureHttp = true))
        }
        val task = CoroutineTask<Unit, Profile>(this, execute = { runtime.service(Network.key).get("/v1/profiles/demo", Profile.serializer()) })
        try {
            runtime.service(Logging.key).info("consumer", "关闭日志不应输出")
            task.start(Unit).join()
            check(task.state.value is LoadState.Success)
            check(events == 0) { "per-module 日志阶段：关闭时仍有输出" }
            println("PER_MODULE_NETWORK_STATE_LOGGING_DISABLED_OK")
        } finally { task.close(); runtime.close() }
    }
}
