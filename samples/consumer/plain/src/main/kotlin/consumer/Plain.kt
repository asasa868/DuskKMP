package consumer

import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.network.Network
import io.github.asasa868.dusk.network.NetworkConfiguration
import io.github.asasa868.dusk.state.CoroutineTask
import io.github.asasa868.dusk.state.LoadState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable

@Serializable
data class Profile(val id: String, val displayName: String)

/** 独立工程只通过精确候选坐标接入网络与状态。 */
fun main() = runBlocking {
    coroutineScope {
        val runtime = Dusk.create { install(Network, NetworkConfiguration("http://127.0.0.1:18891", allowInsecureHttp = true)) }
        val task = CoroutineTask<Unit, Profile>(this, execute = {
            runtime.service(Network.key).get("/v1/profiles/demo", Profile.serializer())
        })
        try {
            task.start(Unit).join()
            val state = task.state.value
            check(state is LoadState.Success && state.value.id == "demo")
            println("PLAIN_NETWORK_STATE_OK")
        } finally { task.close(); runtime.close() }
    }
}
