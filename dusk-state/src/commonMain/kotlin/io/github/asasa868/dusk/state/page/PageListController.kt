package io.github.asasa868.dusk.state.page

import io.github.asasa868.dusk.core.DuskResource
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex

/** 页码只在加载成功后前进。 */
public data class PageListState<T>(
    val items: List<T> = emptyList(), val page: Int = 0, val loading: Boolean = false,
    val endReached: Boolean = false, val error: Throwable? = null,
)

/** 串行加载，重复操作直接拒绝，失败后重试相同页码。 */
public class PageListController<T>(
    scope: CoroutineScope, private val pageSize: Int, private val loader: suspend (Int) -> List<T>,
) : DuskResource {
    init { require(pageSize > 0) }
    private val owner = SupervisorJob(scope.coroutineContext[Job])
    private val tasks = CoroutineScope(scope.coroutineContext + owner)
    private val lock = Mutex()
    private val mutable = MutableStateFlow(PageListState<T>())
    private var failedPage: Int? = null
    public val state: StateFlow<PageListState<T>> = mutable.asStateFlow()

    /** 从第一页重新加载。 */
    public fun refresh(): Job? = submit { 1 }
    /** 短页后停止追加。 */
    public fun loadMore(): Job? = submit { if (it.endReached || it.error != null) null else it.page + 1 }
    /** 仅在失败后接受重试。 */
    public fun retry(): Job? = submit { failedPage }

    private fun submit(select: (PageListState<T>) -> Int?): Job? {
        if (!owner.isActive || !lock.tryLock()) return null
        val before = mutable.value
        val page = select(before)
        if (page == null) { lock.unlock(); return null }
        return tasks.launch {
            mutable.value = before.copy(loading = true, error = null)
            try {
                val items = loader(page).toList()
                ensureActive()
                failedPage = null
                mutable.value = PageListState(if (page == 1) items else before.items + items, page, endReached = items.size < pageSize)
            } catch (error: CancellationException) {
                mutable.value = before
                throw error
            } catch (error: Exception) {
                failedPage = page
                mutable.value = before.copy(error = error)
            }
        }.also { job -> job.invokeOnCompletion { lock.unlock() } }
    }

    override suspend fun close() { owner.cancelAndJoin() }
}
