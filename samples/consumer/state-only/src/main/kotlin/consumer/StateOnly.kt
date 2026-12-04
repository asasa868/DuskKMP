package consumer

import io.github.asasa868.dusk.state.CoroutineTask
import io.github.asasa868.dusk.state.LoadState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking

/** 不选择网络能力时，只使用状态与协程依赖。 */
fun main() = runBlocking {
    coroutineScope {
        val task = CoroutineTask<Unit, Int>(this, execute = { 42 })
        try {
            task.start(Unit).join()
            check(task.state.value == LoadState.Success(42))
            println("STATE_ONLY_RUN_OK")
        } finally { task.close() }
    }
}
