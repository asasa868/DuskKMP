/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 阅读页面状态、分页恢复、会话失效、写入反馈与历史管理。
 */
package io.github.asasa868.dusk.samples.compose.reader

import io.github.asasa868.dusk.webview.core.DuskWebViewPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** 内容项保留原始标识，收藏列表的收藏编号与原文编号不得混用。 */
internal data class ReaderItem(
    val title: String,
    val subtitle: String = "",
    val link: String = "",
    val id: Int? = null,
    val raw: JsonObject = JsonObject(emptyMap()),
)

internal data class ReaderQuery(val endpoint: WanEndpoint, val params: Params)

/** 历史只保存原文标题与安全地址，不保存账号、表单或接口响应。 */
internal data class ReadingRecord(val title: String, val link: String)

internal data class ReaderState(
    val query: ReaderQuery? = null,
    val items: List<ReaderItem> = emptyList(),
    val loading: Boolean = false,
    val failure: WanResult.Failure? = null,
    val exhausted: Boolean = false,
    val nextPage: Int? = null,
    val account: String? = null,
    val accountId: Int? = null,
    val sessionExpired: Boolean = false,
    val notice: String? = null,
    val original: ReadingRecord? = null,
    val history: List<ReadingRecord> = emptyList(),
)

/** 控制器拥有单个页面请求，切换页面与关闭时取消，旧结果不得覆盖新页面。 */
internal class ReaderPresenter(scope: CoroutineScope, private val gateway: WanGateway) {
    private val lifetime = SupervisorJob(scope.coroutineContext[Job])
    private val requests = CoroutineScope(scope.coroutineContext + lifetime)
    private val mutableState = MutableStateFlow(ReaderState())
    val state: StateFlow<ReaderState> = mutableState.asStateFlow()
    private var request: Job? = null
    private var generation = 0L
    private var failedQuery: ReaderQuery? = null
    private var failedAppend = false
    private var writing = false
    private var closed = false

    /** 读取列表或详情，刷新失败保留已有内容，分页失败保留原页码供显式重试。 */
    fun load(endpoint: WanEndpoint, params: Params = emptyMap(), append: Boolean = false) {
        if (closed) return
        require(endpoint.readOnly)
        request?.cancel()
        val ticket = ++generation
        writing = false
        failedQuery = null
        val query = ReaderQuery(endpoint, params.toMap())
        val previous = mutableState.value
        val sameContent = previous.query?.let { it.endpoint == endpoint && it.params - "page" == params - "page" } == true
        val keepItems = sameContent
        mutableState.update { it.copy(
            query = query, items = if (keepItems) it.items else emptyList(),
            loading = true, failure = null, notice = null,
            exhausted = if (append && sameContent) it.exhausted else false,
            nextPage = if (append && sameContent) it.nextPage else null,
        ) }
        request = requests.launch {
            try {
                val result = gateway.execute(endpoint, params)
                if (ticket != generation) return@launch
                when (result) {
                    is WanResult.Success -> {
                        val items = readerContent(endpoint, result.data)
                        val page = params["page"] as? Int
                        val body = result.data as? JsonObject
                        val pagination = (body?.get("shareArticles") as? JsonObject) ?: body
                        val over = (pagination?.get("over") as? JsonPrimitive)?.booleanOrNull == true
                        val curPage = pagination?.int("curPage")
                        val pageCount = pagination?.int("pageCount")
                        val exhausted = page == null || items.isEmpty() || over ||
                            (curPage != null && pageCount != null && curPage >= pageCount)
                        failedQuery = null
                        mutableState.update { it.copy(
                            items = if (append && sameContent) mergeItems(it.items, items) else items,
                            loading = false, failure = null, exhausted = exhausted,
                            nextPage = if (exhausted || page == null || page == Int.MAX_VALUE) null else page + 1,
                            account = if (endpoint == WanEndpoint.userInfo) {
                                val profile = (body?.get("userInfo") as? JsonObject) ?: body
                                profile?.text("nickname")?.ifBlank { profile.text("username") }?.takeIf(String::isNotBlank) ?: it.account
                            } else it.account,
                            accountId = if (endpoint == WanEndpoint.userInfo) {
                                ((body?.get("userInfo") as? JsonObject) ?: body)?.int("id") ?: it.accountId
                            } else it.accountId,
                        ) }
                    }
                    is WanResult.Failure -> {
                        failedQuery = query
                        failedAppend = append
                        fail(result)
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: SerializationException) {
                if (ticket == generation) {
                    failedQuery = query
                    failedAppend = append
                    fail(WanResult.Failure(WanResult.Kind.DECODING, "服务列表数据格式异常"))
                }
            }
            catch (_: Exception) {
                if (ticket == generation) {
                    failedQuery = query
                    failedAppend = append
                    fail(WanResult.Failure(WanResult.Kind.TRANSPORT, "读取失败，请稍后重试"))
                }
            }
        }
    }

    /** 下一页在成功后才推进，重复点击与末页不会产生额外请求。 */
    fun next() {
        val value = mutableState.value
        if (value.loading || value.failure != null || value.exhausted) return
        val query = value.query ?: return
        val page = value.nextPage ?: return
        load(query.endpoint, query.params + ("page" to page), append = true)
    }

    /** 只重试读取，写入失败必须由用户检查服务端结果后重新提交。 */
    fun retry() { failedQuery?.let { load(it.endpoint, it.params, failedAppend) } }

    /** 写操作不自动重试，成功后显式刷新来源列表。 */
    fun submit(endpoint: WanEndpoint, params: Params = emptyMap(), refresh: ReaderQuery? = state.value.query) {
        if (closed || mutableState.value.loading) return
        require(!endpoint.readOnly)
        request?.cancel()
        val ticket = ++generation
        writing = true
        failedQuery = null
        mutableState.update { it.copy(loading = true, failure = null, notice = null) }
        request = requests.launch {
            try {
                val result = gateway.execute(endpoint, params)
                if (ticket != generation) return@launch
                writing = false
                when (result) {
                    is WanResult.Failure -> {
                        fail(result)
                        if (result.kind in setOf(WanResult.Kind.HTTP, WanResult.Kind.TIMEOUT, WanResult.Kind.TRANSPORT)) {
                            notify("未能确认写入结果，请刷新列表后再决定是否重试")
                        }
                    }
                    is WanResult.Success -> {
                        if (endpoint == WanEndpoint.login || endpoint == WanEndpoint.register || endpoint == WanEndpoint.logout) {
                            mutableState.update { it.copy(
                                account = if (endpoint == WanEndpoint.logout) null else (params["username"] as? String),
                                accountId = if (endpoint == WanEndpoint.logout) null else (result.data as? JsonObject)?.int("id"),
                                sessionExpired = false, items = emptyList(), query = null, nextPage = null, exhausted = false,
                            ) }
                        }
                        mutableState.update { it.copy(loading = false, failure = null, notice = "操作已完成") }
                        if (refresh != null && endpoint !in setOf(WanEndpoint.login, WanEndpoint.register, WanEndpoint.logout)) {
                            load(refresh.endpoint, refresh.params.let { if ("page" in it) it + ("page" to refresh.endpoint.firstPage) else it })
                        }
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (ticket == generation) {
                    writing = false
                    fail(WanResult.Failure(WanResult.Kind.TRANSPORT, "未能确认操作结果，请刷新列表后再决定是否重试"))
                }
            }
        }
    }

    private fun fail(failure: WanResult.Failure) {
        mutableState.update { value ->
            if (failure.kind == WanResult.Kind.SESSION) {
                failedQuery = null
                value.copy(loading = false, failure = failure, account = null, accountId = null, sessionExpired = true,
                    items = emptyList(), nextPage = null, exhausted = true)
            } else value.copy(loading = false, failure = failure)
        }
    }

    /** 页面离开后作废在途结果；写入取消可能已到达服务端，提示用户刷新确认。 */
    fun cancel() {
        ++generation
        request?.cancel()
        mutableState.update { it.copy(loading = false, notice = if (writing)
            "请求已取消，写入可能已生效，请刷新确认" else "请求已取消") }
        writing = false
    }

    /** 辅助页面不能把上一页内容误作搜索结果或诊断成功。 */
    fun leavePage() {
        val wasWriting = writing
        cancel()
        failedQuery = null
        mutableState.update { it.copy(query = null, items = emptyList(), failure = null, nextPage = null, exhausted = false,
            notice = if (wasWriting) it.notice else null) }
    }

    /** 原文仅允许普通网页地址，历史按地址去重并限制到一百条。 */
    fun open(item: ReaderItem) {
        if (!DuskWebViewPolicy().isUrlAllowed(item.link)) {
            mutableState.update { it.copy(notice = "原文地址不可用") }
            return
        }
        val record = ReadingRecord(item.title, item.link)
        mutableState.update { it.copy(original = record, history = (listOf(record) + it.history.filter { old -> old.link != record.link }).take(100)) }
    }

    fun closeOriginal() { mutableState.update { it.copy(original = null) } }
    fun clearHistory() { mutableState.update { it.copy(history = emptyList()) } }

    /** 恢复仅允许安全网页历史，损坏数据由宿主提示后保留为空。 */
    fun restoreHistory(records: List<ReadingRecord>) {
        mutableState.update { it.copy(history = records.filter { record ->
            DuskWebViewPolicy().isUrlAllowed(record.link)
        }.distinctBy { record -> record.link }.take(100)) }
    }

    fun notify(message: String) { mutableState.update { it.copy(notice = message) } }

    /** 关闭由本控制器启动的请求，不关闭宿主借用的网络服务。 */
    suspend fun close() { closed = true; ++generation; lifetime.cancelAndJoin() }
}

/** 搜索虽使用表单方法，仍属于无写入副作用的读取。 */
internal val WanEndpoint.readOnly: Boolean get() =
    (method == io.ktor.http.HttpMethod.Get && this != WanEndpoint.logout) || this == WanEndpoint.search

/** 各接口沿用原服务首个页码，不能统一从零开始。 */
internal val WanEndpoint.firstPage: Int get() = when (this) {
    WanEndpoint.articles, WanEndpoint.collections, WanEndpoint.search, WanEndpoint.square, WanEndpoint.latestProjects -> 0
    else -> 1
}

internal fun JsonObject.text(key: String): String = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
internal fun JsonObject.int(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull

/** 提取分页、分享、层级目录和详情数据，空集合保留为空态。 */
internal fun readerItems(data: JsonElement): List<ReaderItem> {
    return when (data) {
    JsonNull -> emptyList()
    is JsonArray -> data.flatMap(::readerItems)
    is JsonObject -> {
        val nested = data["datas"] ?: data["shareArticles"]
        if (nested != null) readerItems(nested)
        else {
            val harmony = listOf("links", "open_sources", "tools").mapNotNull { key -> data[key] as? JsonObject }
            val artifacts = data["artifactMap"] as? JsonObject
            if (harmony.isNotEmpty()) return harmony.flatMap(::readerItems)
            if (artifacts != null) return artifacts.values.flatMap(::readerItems)
            val title = listOf("title", "name", "username", "artifact", "contentMd", "content", "nickName", "desc").firstNotNullOfOrNull { key -> data.text(key).takeIf { it.isNotBlank() } }
            val children = listOf("articles", "articleList", "children", "replyComments").flatMap { key -> data[key]?.let(::readerItems).orEmpty() }
            val item = ReaderItem(
                title = readableText(title ?: "详情"),
                subtitle = listOf("author", "shareUser", "userName", "niceDate", "chapterName", "dateStr", "desc", "coinCount", "rank", "reason", "version", "group")
                    .map { key -> data.text(key) }.filter { it.isNotBlank() }.joinToString(" · "),
                link = data.text("link").ifBlank { data.text("url") }.ifBlank { data.text("fullLink") },
                id = data.int("id"), raw = data,
            )
            val profile = data["userInfo"] as? JsonObject
            val coins = data["coinInfo"] as? JsonObject
            if (profile != null || coins != null) listOfNotNull(
                profile?.let { ReaderItem(it.text("nickname").ifBlank { it.text("username") }, subtitle = "账号信息") },
                coins?.let { ReaderItem("积分 ${it.text("coinCount")}", subtitle = "排名 ${it.text("rank")}") },
            ) else listOf(item) + children
        }
    }
    is JsonPrimitive -> listOf(ReaderItem(data.content))
    }
}

/** 分页结构缺损属于解码失败，不能把错误对象渲染为成功的空列表。 */
internal fun readerContent(endpoint: WanEndpoint, data: JsonElement): List<ReaderItem> {
    if (endpoint == WanEndpoint.unreadCount) {
        val count = (data as? JsonPrimitive)?.intOrNull?.takeIf { it >= 0 }
            ?: throw SerializationException("未读数量错误")
        return listOf(ReaderItem("未读消息：$count"))
    }
    if (endpoint in paginatedEndpoints) {
        val root = data as? JsonObject ?: throw SerializationException("缺少分页对象")
        val page = (if (endpoint == WanEndpoint.shares || endpoint == WanEndpoint.privateArticles) root["shareArticles"] as? JsonObject else root)
            ?: throw SerializationException("缺少分享分页")
        if (page["datas"] !is JsonArray || (page["over"] as? JsonPrimitive)?.booleanOrNull == null) {
            throw SerializationException("缺少分页条目或终止标记")
        }
    }
    return readerItems(data)
}

private fun readableText(value: String): String = value.replace(Regex("<[^>]*>"), "")
    .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
    .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")

private val paginatedEndpoints = setOf(WanEndpoint.articles, WanEndpoint.projects, WanEndpoint.collections, WanEndpoint.search,
    WanEndpoint.todos, WanEndpoint.ranking, WanEndpoint.coins, WanEndpoint.square, WanEndpoint.shares, WanEndpoint.privateArticles,
    WanEndpoint.questions, WanEndpoint.comments, WanEndpoint.unread, WanEndpoint.read, WanEndpoint.wxArticles, WanEndpoint.latestProjects)

private fun mergeItems(old: List<ReaderItem>, incoming: List<ReaderItem>): List<ReaderItem> = (old + incoming).distinctBy {
    it.id?.let { id -> "id:$id" } ?: it.link.ifBlank { it.title + it.subtitle }
}
