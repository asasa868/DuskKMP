/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 阅读消费者的正常用例、分页边界、会话清理、并发取消与输入失败回归。
 */
@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package io.github.asasa868.dusk.samples.compose.reader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class ReaderPresenterTest {
    @Test
    fun firstPageSuccessLoadsMoreWithoutDuplicateArticlesAndStopsAtEnd() = runTest {
        val paths = mutableListOf<String>()
        val presenter = ReaderPresenter(backgroundScope, WanGateway { request ->
            paths += request.path
            if (request.path.contains("/0/")) page(1, false, 1, 2) else page(2, true, 2, 3)
        })
        try {
            presenter.load(WanEndpoint.articles, mapOf("page" to 0))
            runCurrent()
            assertEquals(listOf(1, 2), presenter.state.value.items.map { it.id })
            assertEquals(1, presenter.state.value.nextPage)

            presenter.next()
            presenter.next()
            runCurrent()

            assertEquals(listOf(1, 2, 3), presenter.state.value.items.map { it.id })
            assertEquals(listOf("article/list/0/json", "article/list/1/json"), paths)
            assertTrue(presenter.state.value.exhausted)
            presenter.next()
            runCurrent()
            assertEquals(2, paths.size)
        } finally { presenter.close() }
    }

    @Test
    fun failedNextPageKeepsItemsAndRetriesSamePage() = runTest {
        var nextAttempts = 0
        val paths = mutableListOf<String>()
        val presenter = ReaderPresenter(backgroundScope, WanGateway { request ->
            paths += request.path
            if (request.path.contains("/0/")) page(1, false, 1)
            else if (++nextAttempts == 1) WanResponse(503, "不可用") else page(2, true, 2)
        })
        try {
            presenter.load(WanEndpoint.articles, mapOf("page" to 0))
            runCurrent()
            presenter.next()
            runCurrent()
            assertEquals(listOf(1), presenter.state.value.items.map { it.id })
            assertEquals(503, presenter.state.value.failure?.httpStatus)

            presenter.retry()
            runCurrent()

            assertEquals(listOf(1, 2), presenter.state.value.items.map { it.id })
            assertEquals(listOf("article/list/0/json", "article/list/1/json", "article/list/1/json"), paths)
            assertNull(presenter.state.value.failure)
        } finally { presenter.close() }
    }

    @Test
    fun emptyListsAndChangingSearchDoNotReusePreviousResults() = runTest {
        val presenter = ReaderPresenter(backgroundScope, WanGateway { request ->
            if (request.form["k"] == "第一词") page(1, false, 1) else page(1, true)
        })
        try {
            presenter.load(WanEndpoint.search, mapOf("page" to 0, "k" to "第一词"))
            runCurrent()
            assertEquals(1, presenter.state.value.items.size)

            presenter.load(WanEndpoint.search, mapOf("page" to 0, "k" to "第二词"))
            assertTrue(presenter.state.value.items.isEmpty())
            runCurrent()

            assertTrue(presenter.state.value.items.isEmpty())
            assertTrue(presenter.state.value.exhausted)
            assertNull(presenter.state.value.failure)
        } finally { presenter.close() }
    }

    @Test
    fun sessionExpiryClearsAccountAndPrivateContentWithoutAutomaticWriteRetry() = runTest {
        var collectionLoads = 0
        val presenter = ReaderPresenter(backgroundScope, WanGateway { request ->
            when (request.path) {
                "user/login" -> success("{}")
                else -> if (++collectionLoads == 1) page(1, false, 7) else WanResponse(200, "{\"errorCode\":-1001,\"data\":null}")
            }
        })
        try {
            presenter.submit(WanEndpoint.login, mapOf("username" to "读者", "password" to "secret"))
            runCurrent()
            assertEquals("读者", presenter.state.value.account)
            presenter.load(WanEndpoint.collections, mapOf("page" to 0))
            runCurrent()
            assertEquals(1, presenter.state.value.items.size)

            presenter.next()
            runCurrent()

            assertNull(presenter.state.value.account)
            assertTrue(presenter.state.value.items.isEmpty())
            assertTrue(presenter.state.value.sessionExpired)
            assertEquals(WanResult.Kind.SESSION, presenter.state.value.failure?.kind)
            presenter.retry()
            runCurrent()
            assertEquals(2, collectionLoads)
        } finally { presenter.close() }
    }

    @Test
    fun successfulWriteRefreshesFromFirstPageAndFailedWriteIsNeverReplayed() = runTest {
        val requests = mutableListOf<WanRequest>()
        val presenter = ReaderPresenter(backgroundScope, WanGateway { request ->
            requests += request
            if (request.path == "lg/collect/8/json") WanResponse(500, "未知结果")
            else if (request.method.value == "POST") success("null") else page(1, false, 7)
        })
        try {
            presenter.load(WanEndpoint.collections, mapOf("page" to 3))
            runCurrent()
            presenter.submit(WanEndpoint.uncollect, mapOf("id" to 7))
            runCurrent()
            assertEquals(listOf("lg/collect/list/3/json", "lg/uncollect/7/json", "lg/collect/list/0/json"), requests.map { it.path })
            assertEquals(mapOf("originId" to "-1"), requests[1].form)

            presenter.submit(WanEndpoint.collect, mapOf("id" to 8))
            runCurrent()
            val count = requests.size
            presenter.retry()
            runCurrent()

            assertEquals(count, requests.size)
            assertEquals(WanResult.Kind.HTTP, presenter.state.value.failure?.kind)
            assertEquals(listOf(7), presenter.state.value.items.map { it.id })
        } finally { presenter.close() }
    }

    @Test
    fun cancelledOldRequestCannotOverwriteCurrentPage() = runTest {
        val release = CompletableDeferred<Unit>()
        val presenter = ReaderPresenter(backgroundScope, WanGateway { request ->
            if (request.path == "article/list/0/json") withContext(NonCancellable) { release.await(); page(1, true, 1) }
            else page(1, true, 2)
        })
        try {
            presenter.load(WanEndpoint.articles, mapOf("page" to 0))
            runCurrent()
            presenter.load(WanEndpoint.square, mapOf("page" to 0))
            runCurrent()
            release.complete(Unit)
            runCurrent()

            assertEquals(WanEndpoint.square, presenter.state.value.query?.endpoint)
            assertEquals(listOf(2), presenter.state.value.items.map { it.id })
            assertFalse(presenter.state.value.loading)
        } finally { release.complete(Unit); presenter.close() }
    }

    @Test
    fun cancellingWriteWarnsAboutUnknownOutcomeAndCloseCancelsTransport() = runTest {
        var cancellations = 0
        val presenter = ReaderPresenter(backgroundScope, WanGateway {
            try { awaitCancellation() } finally { cancellations++ }
        })
        presenter.submit(WanEndpoint.collect, mapOf("id" to 1))
        runCurrent()
        presenter.cancel()
        runCurrent()
        assertTrue(presenter.state.value.notice.orEmpty().contains("可能已生效"))
        assertFalse(presenter.state.value.loading)
        assertNull(presenter.state.value.failure)

        presenter.load(WanEndpoint.articles, mapOf("page" to 0))
        runCurrent()
        presenter.close()

        assertEquals(2, cancellations)
        presenter.load(WanEndpoint.articles, mapOf("page" to 1))
        runCurrent()
        assertEquals(2, cancellations)
    }

    @Test
    fun historyRejectsUnsafeAddressesAndKeepsLatestHundredUniqueRecords() = runTest {
        val presenter = ReaderPresenter(backgroundScope, WanGateway { error("历史不发请求") })
        try {
            presenter.open(ReaderItem("非法", link = "javascript:alert(1)"))
            assertTrue(presenter.state.value.history.isEmpty())
            assertNull(presenter.state.value.original)
            repeat(101) { presenter.open(ReaderItem("文章$it", link = "https://example.com/$it")) }
            presenter.open(ReaderItem("重新阅读", link = "https://example.com/50"))

            assertEquals(100, presenter.state.value.history.size)
            assertEquals("重新阅读", presenter.state.value.history.first().title)
            assertEquals(1, presenter.state.value.history.count { it.link.endsWith("/50") })
            presenter.closeOriginal()
            assertNull(presenter.state.value.original)
            presenter.clearHistory()
            assertTrue(presenter.state.value.history.isEmpty())
        } finally { presenter.close() }
    }

    @Test
    fun formValidatesDatesPasswordsNumbersAndWebAddresses() {
        val form = ReaderForm(WanEndpoint.addTodo)
        val values = mapOf("title" to "阅读", "content" to "", "date" to "2028-02-29", "type" to "0", "priority" to "1")
        assertEquals(1, form.parameters(values)["priority"])
        assertFailsWith<IllegalArgumentException> { form.parameters(values + ("date" to "2026-02-29")) }
        assertFailsWith<IllegalArgumentException> { form.parameters(values + ("priority" to "99999999999999")) }
        assertFailsWith<IllegalArgumentException> { form.parameters(values + ("title" to " ")) }
        assertFailsWith<IllegalArgumentException> { ReaderForm(WanEndpoint.register).parameters(mapOf("username" to "读者", "password" to "a", "repassword" to "b")) }
        assertFailsWith<IllegalArgumentException> { ReaderForm(WanEndpoint.addTool).parameters(mapOf("name" to "网站", "link" to "file:///secret")) }
        assertEquals(mapOf("page" to 1, "orderby" to 4), ReaderForm(WanEndpoint.todos, mapOf("page" to 1)).parameters(mapOf("orderby" to "4")))
    }

    @Test
    fun sharingAndHierarchicalResponsesBecomeReadableItems() {
        assertEquals(listOf(7), readerItems(Json.parseToJsonElement("{\"shareArticles\":{\"datas\":[{\"id\":7,\"title\":\"文章\"}]}}")).map { it.id })
        assertEquals(listOf("分类", "子分类"), readerItems(Json.parseToJsonElement("{\"name\":\"分类\",\"children\":[{\"name\":\"子分类\"}]}")).map { it.title })
        assertTrue(readerItems(Json.parseToJsonElement("[]")).isEmpty())
        assertTrue(readerItems(Json.parseToJsonElement("null")).isEmpty())
    }

    @Test
    fun malformedPaginationIsFailureInsteadOfSuccessfulEmptyContent() = runTest {
        val presenter = ReaderPresenter(backgroundScope, WanGateway { success("{}") })
        try {
            presenter.load(WanEndpoint.articles, mapOf("page" to 0))
            runCurrent()

            assertEquals(WanResult.Kind.DECODING, presenter.state.value.failure?.kind)
            assertTrue(presenter.state.value.items.isEmpty())
            assertFalse(presenter.state.value.loading)
            assertNull(presenter.state.value.nextPage)
        } finally { presenter.close() }
    }

    @Test
    fun harmonySectionsArtifactVersionsAndCommentRepliesRemainReadable() {
        val harmony = Json.parseToJsonElement("{\"links\":{\"name\":\"链接\",\"articleList\":[{\"title\":\"文档\"}]},\"open_sources\":{\"name\":\"开源\",\"articleList\":[]},\"tools\":{\"name\":\"工具\",\"articleList\":[]}}")
        assertEquals(listOf("链接", "文档", "开源", "工具"), readerItems(harmony).map { it.title })
        val artifacts = Json.parseToJsonElement("[{\"groupName\":\"androidx.example\",\"artifactMap\":{\"example\":[{\"artifact\":\"example\",\"version\":\"1.0\",\"group\":\"androidx.example\"}]}}]")
        assertEquals("example", readerItems(artifacts).single().title)
        assertTrue(readerItems(artifacts).single().subtitle.contains("1.0"))
        val comments = Json.parseToJsonElement("{\"contentMd\":\"评论\",\"replyComments\":[{\"contentMd\":\"回复\"}]}")
        assertEquals(listOf("评论", "回复"), readerItems(comments).map { it.title })
        assertEquals("未读消息：3", readerContent(WanEndpoint.unreadCount, Json.parseToJsonElement("3")).single().title)
        assertEquals("标题 & 内容", readerItems(Json.parseToJsonElement("{\"title\":\"<b>标题</b> &amp; 内容\"}")).single().title)
    }

    @Test
    fun fiveHomePagesMatchOriginalConsumerAndRespectPageOrigins() {
        assertEquals(listOf("首页", "体系", "公众号", "导航", "我的"),
            listOf(ReaderPage.HOME, ReaderPage.TREE, ReaderPage.WX, ReaderPage.NAVIGATION, ReaderPage.ACCOUNT).map { it.title })
        assertEquals(WanEndpoint.articles, ReaderPage.HOME.sources.first())
        assertEquals(WanEndpoint.tree, ReaderPage.TREE.sources.first())
        assertEquals(WanEndpoint.wxChapters, ReaderPage.WX.sources.first())
        assertEquals(WanEndpoint.navigation, ReaderPage.NAVIGATION.sources.first())
        assertEquals(WanEndpoint.userInfo, ReaderPage.ACCOUNT.sources.first())
        assertEquals(0, WanEndpoint.collections.firstPage)
        assertEquals(1, WanEndpoint.projects.firstPage)
        assertEquals(1, WanEndpoint.todos.firstPage)
        assertEquals(1, WanEndpoint.wxArticles.firstPage)
    }

    @Test
    fun switchingSourceInvalidatesPreviousFailureBeforeCurrentRequestCompletes() = runTest {
        val requests = mutableListOf<String>()
        val presenter = ReaderPresenter(backgroundScope, WanGateway { request ->
            requests += request.path
            if (request.path == "article/list/0/json") WanResponse(503, "暂不可用")
            else awaitCancellation()
        })
        try {
            presenter.load(WanEndpoint.articles, mapOf("page" to 0))
            runCurrent()
            assertEquals(WanResult.Kind.HTTP, presenter.state.value.failure?.kind)

            presenter.load(WanEndpoint.square, mapOf("page" to 0))
            runCurrent()
            presenter.retry()
            runCurrent()

            assertEquals(listOf("article/list/0/json", "user_article/list/0/json"), requests)
            assertEquals(WanEndpoint.square, presenter.state.value.query?.endpoint)
            assertTrue(presenter.state.value.loading)
        } finally { presenter.close() }
    }

    private fun success(data: String) = WanResponse(200, "{\"errorCode\":0,\"errorMsg\":\"\",\"data\":$data}")

    private fun page(current: Int, over: Boolean, vararg ids: Int): WanResponse = success(
        "{\"curPage\":$current,\"over\":$over,\"datas\":[" + ids.joinToString(",") { id ->
            "{\"id\":$id,\"title\":\"文章$id\",\"link\":\"https://example.com/$id\"}"
        } + "]}",
    )
}
