package consumer

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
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

private class EmptyApplier : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) {}
    override fun insertBottomUp(index: Int, instance: Unit) {}
    override fun remove(index: Int, count: Int) {}
    override fun move(from: Int, to: Int, count: Int) {}
    override fun onClear() {}
}

@Composable
private fun VerifyProfile(profile: Profile) { check(profile.displayName == "林远") }

/** 真实执行一次组合，让独立界面消费者通过已发布候选类型完成网络与状态。 */
fun main() = runBlocking {
    coroutineScope {
        val runtime = Dusk.create { install(Network, NetworkConfiguration("http://127.0.0.1:18891", allowInsecureHttp = true)) }
        val task = CoroutineTask<Unit, Profile>(this, execute = { runtime.service(Network.key).get("/v1/profiles/demo", Profile.serializer()) })
        val recomposer = Recomposer(coroutineContext)
        val composition = Composition(EmptyApplier(), recomposer)
        try {
            task.start(Unit).join()
            val state = task.state.value
            check(state is LoadState.Success)
            composition.setContent { VerifyProfile(state.value) }
            println("COMPOSE_NETWORK_STATE_OK")
        } finally {
            composition.dispose()
            recomposer.close()
            task.close()
            runtime.close()
        }
    }
}
