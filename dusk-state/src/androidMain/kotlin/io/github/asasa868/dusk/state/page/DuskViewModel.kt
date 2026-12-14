package io.github.asasa868.dusk.state.page

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineScope

/** 将轻量页面快照写进系统保存状态，重建时按版本恢复。 */
public class SavedPageStore(private val handle: SavedStateHandle) : PageSnapshotStore {
    override fun read(key: String): PageSnapshot? {
        val value = handle.get<String>("dusk.page.$key") ?: return null
        return PageSnapshot(value.substringBefore(':').toInt(), key, value.substringAfter(':'))
    }
    override fun write(snapshot: PageSnapshot) {
        handle["dusk.page." + snapshot.pageKey] = snapshot.schema.toString() + ":" + snapshot.payload
    }
    override fun remove(key: String) { handle.remove<String>("dusk.page.$key") }
}

/** 由活动创建，系统保存前调用页面的保存方法。 */
public open class DuskViewModel<S : Any, E : Any>(
    handle: SavedStateHandle, scope: CoroutineScope, key: String, initial: S, codec: StateCodec<S>, schema: Int = 1,
) : ViewModel() {
    public val page: PageController<S, E> = PageController(initial, scope, recovery = PageRecovery(key, codec, SavedPageStore(handle), schema))
    override fun onCleared() { page.cancel(); super.onCleared() }
}
