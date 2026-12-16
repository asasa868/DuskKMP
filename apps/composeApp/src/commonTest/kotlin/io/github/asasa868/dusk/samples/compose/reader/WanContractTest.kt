/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 按方案附录逐项固定五十三项请求，并覆盖业务信封、取消和目的地限制。
 */
package io.github.asasa868.dusk.samples.compose.reader

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.FailureCategory
import io.github.asasa868.dusk.network.NetworkException
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 期望表独立于枚举声明，修改声明不能同时悄悄改变验收值。 */
class WanContractTest {
    @Test
    fun allFiftyThreeRequestsMatchAppendix() = runTest {
        val fixtures = contracts.lines().filter { it.isNotBlank() }.map { it.split('|') }
        assertEquals(53, fixtures.size)
        assertEquals((1..53).map { "B" + it.toString().padStart(2, '0') }, fixtures.map { it[0] })
        assertEquals(fixtures.map { it[1] }, WanEndpoint.entries.map { it.name })
        for (row in fixtures) {
            val endpoint = WanEndpoint.valueOf(row[1])
            var captured: WanRequest? = null
            val gateway = WanGateway { request ->
                captured = request
                WanResponse(200, "{\"errorCode\":0,\"errorMsg\":\"\",\"data\":{}}")
            }
            val params: Params = pairs(row[6]).mapValues { (key, value) ->
                if (key in numericKeys) value.toInt() else value
            }

            assertIs<WanResult.Success>(gateway.execute(endpoint, params), row[0])

            val actual = captured ?: error(row[0])
            assertEquals(row[0], endpoint.code)
            assertEquals(HttpMethod.parse(row[2]), actual.method, row[0])
            assertEquals(row[3], actual.path, row[0])
            assertEquals(pairs(row[4]), actual.query, row[0])
            assertEquals(pairs(row[5]), actual.form, row[0])
        }
    }

    @Test
    fun nullableDataIsAcceptedOnlyForDeclaredOperations() = runTest {
        val nullable = setOf("logout", "collect", "updateCollection", "uncollectOrigin", "uncollect", "deleteTool", "deleteTodo", "deleteShare", "addShare")
        assertEquals(nullable, WanEndpoint.entries.filter { it.nullable }.map { it.name }.toSet())
        for (data in listOf("", ",\"data\":null")) {
            val gateway = WanGateway { WanResponse(200, "{\"errorCode\":0,\"errorMsg\":\"\"$data}") }
            assertEquals(JsonNull, assertIs<WanResult.Success>(gateway.execute(WanEndpoint.logout)).data)
            assertEquals(WanResult.Kind.DECODING, assertIs<WanResult.Failure>(gateway.execute(WanEndpoint.banners)).kind)
        }
    }

    @Test
    fun invalidArgumentsNeverReachTransport() = runTest {
        var calls = 0
        val gateway = WanGateway { calls++; error("不应发送") }
        for (params in listOf(emptyMap(), mapOf("page" to "0"), mapOf("page" to 0L), mapOf("page" to 0, "unknown" to 1))) {
            assertEquals(WanResult.Kind.ARGUMENT, assertIs<WanResult.Failure>(gateway.execute(WanEndpoint.articles, params)).kind)
        }
        assertEquals(WanResult.Kind.ARGUMENT, assertIs<WanResult.Failure>(gateway.execute(WanEndpoint.login, mapOf("username" to 12, "password" to "secret"))).kind)
        assertEquals(0, calls)
    }

    @Test
    fun optionalNullsAreOmittedAndDefaultsCanBeOverridden() {
        assertEquals(emptyMap(), compileRequest(WanEndpoint.articles, mapOf("page" to 0, "cid" to null, "author" to null)).query)
        assertEquals(mapOf("orderby" to "2", "status" to "0", "type" to "1", "priority" to "2"),
            compileRequest(WanEndpoint.todos, mapOf("page" to 1, "orderby" to 2, "status" to 0, "type" to 1, "priority" to 2)).query)
        assertEquals(mapOf("originId" to "5"), compileRequest(WanEndpoint.uncollect, mapOf("id" to 7, "originId" to 5)).form)
        assertEquals(mapOf("k" to "中文 & + / ?"), compileRequest(WanEndpoint.wxArticles, mapOf("id" to 7, "page" to 1, "k" to "中文 & + / ?")).query)
    }

    @Test
    fun sessionBusinessHttpAndMalformedResponsesRemainDistinct() = runTest {
        val fixtures = listOf(
            WanResponse(200, "{\"errorCode\":-1001,\"errorMsg\":\"secret\"}") to WanResult.Kind.SESSION,
            WanResponse(200, "{\"errorCode\":-1,\"errorMsg\":\"secret\"}") to WanResult.Kind.BUSINESS,
            WanResponse(429, "secret") to WanResult.Kind.HTTP,
            WanResponse(503, "{\"errorCode\":-1001}") to WanResult.Kind.HTTP,
            WanResponse(200, "<html>secret</html>") to WanResult.Kind.DECODING,
            WanResponse(200, "{\"data\":{}}") to WanResult.Kind.DECODING,
            WanResponse(200, "{\"errorCode\":\"0\",\"data\":{}}") to WanResult.Kind.DECODING,
            WanResponse(200, "[]") to WanResult.Kind.DECODING,
        )
        for ((response, expected) in fixtures) {
            val result = assertIs<WanResult.Failure>(WanGateway { response }.execute(WanEndpoint.banners))
            assertEquals(expected, result.kind)
            assertTrue(!result.message.contains("secret"))
            if (expected == WanResult.Kind.HTTP) assertEquals(response.status, result.httpStatus)
            if (expected == WanResult.Kind.SESSION) assertEquals(-1001, result.businessCode)
        }
    }

    @Test
    fun networkFailuresPreserveCategoryAndHttpStatus() = runTest {
        for ((category, kind) in listOf(FailureCategory.TIMEOUT to WanResult.Kind.TIMEOUT, FailureCategory.HTTP to WanResult.Kind.HTTP,
            FailureCategory.DECODING to WanResult.Kind.DECODING, FailureCategory.TRANSPORT to WanResult.Kind.TRANSPORT,
            FailureCategory.PLATFORM_UNSUPPORTED to WanResult.Kind.UNAVAILABLE)) {
            val gateway = WanGateway { throw NetworkException(DuskFailure("secret", "http_403", category)) }
            val result = assertIs<WanResult.Failure>(gateway.execute(WanEndpoint.banners))
            assertEquals(kind, result.kind)
            if (kind == WanResult.Kind.HTTP) assertEquals(403, result.httpStatus)
        }
    }

    @Test
    fun cancellationPropagatesWithoutBeingConvertedToFailure() = runTest {
        val cancellation = CancellationException("用户离开")
        val gateway = WanGateway { throw cancellation }
        assertEquals(cancellation, assertFailsWith<CancellationException> { gateway.execute(WanEndpoint.banners) })
    }

    @Test
    fun dynamicReadRejectsForeignEncodedAndSessionDestinations() = runTest {
        var calls = 0
        val gateway = WanGateway { calls++; WanResponse(200, "{\"errorCode\":0,\"data\":[]}") }
        for (path in listOf("https://evil.example/banner/json", "//evil.example/banner/json", "../banner/json",
            "article/list/%2e%2e/json", "banner/json?redirect=https://evil.example", "user/logout/json",
            "lg/collect/list/0/json", "user/lg/userinfo/json", "banner\\json", "banner/json#fragment")) {
            assertEquals(WanResult.Kind.ARGUMENT, assertIs<WanResult.Failure>(gateway.get(path)).kind, path)
        }
        assertEquals(0, calls)
        assertIs<WanResult.Success>(gateway.get("article/list/0/json"))
        assertEquals(1, calls)
    }

    private fun pairs(value: String): Map<String, String> = if (value.isEmpty()) emptyMap()
        else value.split('&').associate { entry -> entry.substringBefore('=') to entry.substringAfter('=') }

    private val numericKeys = setOf("page", "id", "cid", "originId", "order_type", "type", "priority", "status", "orderby")

    private val contracts = """
B01|articles|GET|article/list/2/json|cid=7&author=作者&order_type=1||page=2&cid=7&author=作者&order_type=1
B02|banners|GET|banner/json|||
B03|friends|GET|friend/json|||
B04|hotkeys|GET|hotkey/json|||
B05|top|GET|article/top/json|||
B06|tree|GET|tree/json|||
B07|navigation|GET|navi/json|||
B08|projectTree|GET|project/tree/json|||
B09|projects|GET|project/list/2/json|cid=7||page=2&cid=7
B10|login|POST|user/login||username=读者&password=密码|username=读者&password=密码
B11|register|POST|user/register||username=读者&password=密码&repassword=密码|username=读者&password=密码&repassword=密码
B12|logout|GET|user/logout/json|||
B13|collections|GET|lg/collect/list/2/json|||page=2
B14|collect|POST|lg/collect/7/json|||id=7
B15|addCollection|POST|lg/collect/add/json||title=标题&author=作者&link=https://example.com|title=标题&author=作者&link=https://example.com
B16|updateCollection|POST|lg/collect/user_article/update/7/json||title=标题&author=作者&link=https://example.com|id=7&title=标题&author=作者&link=https://example.com
B17|uncollectOrigin|POST|lg/uncollect_originId/7/json|||id=7
B18|uncollect|POST|lg/uncollect/7/json||originId=-1|id=7
B19|userTools|GET|lg/collect/usertools/json|||
B20|addTool|POST|lg/collect/addtool/json||name=网站&link=https://example.com|name=网站&link=https://example.com
B21|updateTool|POST|lg/collect/updatetool/json||id=7&name=网站&link=https://example.com|id=7&name=网站&link=https://example.com
B22|deleteTool|POST|lg/collect/deletetool/json||id=7|id=7
B23|search|POST|article/query/2/json||k=关键字|page=2&k=关键字
B24|addTodo|POST|lg/todo/add/json||title=标题&content=内容&date=2026-12-16&type=0&priority=1|title=标题&content=内容&date=2026-12-16&type=0&priority=1
B25|updateTodo|POST|lg/todo/update/7/json||title=标题&content=内容&date=2026-12-16&status=1&type=0&priority=1|id=7&title=标题&content=内容&date=2026-12-16&status=1&type=0&priority=1
B26|deleteTodo|POST|lg/todo/delete/7/json|||id=7
B27|doneTodo|POST|lg/todo/done/7/json||status=1|id=7&status=1
B28|todos|GET|lg/todo/v2/list/2/json|orderby=4||page=2
B29|ranking|GET|coin/rank/2/json|||page=2
B30|coinInfo|GET|lg/coin/userinfo/json|||
B31|coins|GET|lg/coin/list/2/json|||page=2
B32|square|GET|user_article/list/2/json|||page=2
B33|shares|GET|user/7/share_articles/2/json|||id=7&page=2
B34|privateArticles|GET|user/lg/private_articles/2/json|||page=2
B35|deleteShare|POST|lg/user_article/delete/7/json|||id=7
B36|addShare|POST|lg/user_article/add/json||title=标题&link=https://example.com|title=标题&link=https://example.com
B37|questions|GET|wenda/list/2/json|||page=2
B38|comments|GET|wenda/comments/7/json|||id=7
B39|userInfo|GET|user/lg/userinfo/json|||
B40|unreadCount|GET|message/lg/count_unread/json|||
B41|unread|GET|message/lg/unread_list/2/json|||page=2
B42|read|GET|message/lg/readed_list/2/json|||page=2
B43|wxChapters|GET|wxarticle/chapters/json|||
B44|wxArticles|GET|wxarticle/list/7/2/json|k=关键字||id=7&page=2&k=关键字
B45|latestProjects|GET|article/listproject/2/json|||page=2
B46|tools|GET|tools/list/json|||
B47|tutorials|GET|chapter/547/sublist/json|||
B48|harmony|GET|harmony/index/json|||
B49|popularQuestions|GET|popular/wenda/json|||
B50|columns|GET|popular/column/json|||
B51|routes|GET|popular/route/json|||
B52|mavenPackages|GET|maven_pom/package/json|||
B53|mavenSearch|GET|maven_pom/search/json|k=关键字||k=关键字
""".trimIndent()
}
