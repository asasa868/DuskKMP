/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 暮光阅读的固定操作、参数类型、缺省值及必填数据约束。
 */
package io.github.asasa868.dusk.samples.compose.reader

import io.ktor.http.HttpMethod

internal typealias Params = Map<String, Any?>

internal class Argument(val key: String, val numeric: Boolean, val optional: Boolean, val default: Int? = null)

private fun number(key: String, optional: Boolean = false, default: Int? = null) = Argument(key, true, optional, default)
private fun text(key: String, optional: Boolean = false) = Argument(key, false, optional)

/** 路径占位符始终先替换，余下参数按方法分别进入查询或表单。 */
internal enum class WanEndpoint(
    val code: String,
    val path: String,
    val method: HttpMethod,
    val arguments: List<Argument> = emptyList(),
    val nullable: Boolean = false,
) {
    articles("B01", "article/list/{page}/json", HttpMethod.Get, listOf(number("page"), number("cid", optional = true), text("author", optional = true), number("order_type", optional = true))),
    banners("B02", "banner/json", HttpMethod.Get),
    friends("B03", "friend/json", HttpMethod.Get),
    hotkeys("B04", "hotkey/json", HttpMethod.Get),
    top("B05", "article/top/json", HttpMethod.Get),
    tree("B06", "tree/json", HttpMethod.Get),
    navigation("B07", "navi/json", HttpMethod.Get),
    projectTree("B08", "project/tree/json", HttpMethod.Get),
    projects("B09", "project/list/{page}/json", HttpMethod.Get, listOf(number("page"), number("cid"))),
    login("B10", "user/login", HttpMethod.Post, listOf(text("username"), text("password"))),
    register("B11", "user/register", HttpMethod.Post, listOf(text("username"), text("password"), text("repassword"))),
    logout("B12", "user/logout/json", HttpMethod.Get, nullable = true),
    collections("B13", "lg/collect/list/{page}/json", HttpMethod.Get, listOf(number("page"))),
    collect("B14", "lg/collect/{id}/json", HttpMethod.Post, listOf(number("id")), nullable = true),
    addCollection("B15", "lg/collect/add/json", HttpMethod.Post, listOf(text("title"), text("author"), text("link"))),
    updateCollection("B16", "lg/collect/user_article/update/{id}/json", HttpMethod.Post, listOf(number("id"), text("title"), text("author"), text("link")), nullable = true),
    uncollectOrigin("B17", "lg/uncollect_originId/{id}/json", HttpMethod.Post, listOf(number("id")), nullable = true),
    uncollect("B18", "lg/uncollect/{id}/json", HttpMethod.Post, listOf(number("id"), number("originId", default = -1)), nullable = true),
    userTools("B19", "lg/collect/usertools/json", HttpMethod.Get),
    addTool("B20", "lg/collect/addtool/json", HttpMethod.Post, listOf(text("name"), text("link"))),
    updateTool("B21", "lg/collect/updatetool/json", HttpMethod.Post, listOf(number("id"), text("name"), text("link"))),
    deleteTool("B22", "lg/collect/deletetool/json", HttpMethod.Post, listOf(number("id")), nullable = true),
    search("B23", "article/query/{page}/json", HttpMethod.Post, listOf(number("page"), text("k"))),
    addTodo("B24", "lg/todo/add/json", HttpMethod.Post, listOf(text("title"), text("content"), text("date"), number("type"), number("priority"))),
    updateTodo("B25", "lg/todo/update/{id}/json", HttpMethod.Post, listOf(number("id"), text("title"), text("content"), text("date"), number("status"), number("type"), number("priority"))),
    deleteTodo("B26", "lg/todo/delete/{id}/json", HttpMethod.Post, listOf(number("id")), nullable = true),
    doneTodo("B27", "lg/todo/done/{id}/json", HttpMethod.Post, listOf(number("id"), number("status"))),
    todos("B28", "lg/todo/v2/list/{page}/json", HttpMethod.Get, listOf(number("page"), number("status", optional = true), number("type", optional = true), number("priority", optional = true), number("orderby", default = 4))),
    ranking("B29", "coin/rank/{page}/json", HttpMethod.Get, listOf(number("page"))),
    coinInfo("B30", "lg/coin/userinfo/json", HttpMethod.Get),
    coins("B31", "lg/coin/list/{page}/json", HttpMethod.Get, listOf(number("page"))),
    square("B32", "user_article/list/{page}/json", HttpMethod.Get, listOf(number("page"))),
    shares("B33", "user/{id}/share_articles/{page}/json", HttpMethod.Get, listOf(number("id"), number("page"))),
    privateArticles("B34", "user/lg/private_articles/{page}/json", HttpMethod.Get, listOf(number("page"))),
    deleteShare("B35", "lg/user_article/delete/{id}/json", HttpMethod.Post, listOf(number("id")), nullable = true),
    addShare("B36", "lg/user_article/add/json", HttpMethod.Post, listOf(text("title"), text("link")), nullable = true),
    questions("B37", "wenda/list/{page}/json", HttpMethod.Get, listOf(number("page"))),
    comments("B38", "wenda/comments/{id}/json", HttpMethod.Get, listOf(number("id"))),
    userInfo("B39", "user/lg/userinfo/json", HttpMethod.Get),
    unreadCount("B40", "message/lg/count_unread/json", HttpMethod.Get),
    unread("B41", "message/lg/unread_list/{page}/json", HttpMethod.Get, listOf(number("page"))),
    read("B42", "message/lg/readed_list/{page}/json", HttpMethod.Get, listOf(number("page"))),
    wxChapters("B43", "wxarticle/chapters/json", HttpMethod.Get),
    wxArticles("B44", "wxarticle/list/{id}/{page}/json", HttpMethod.Get, listOf(number("id"), number("page"), text("k", optional = true))),
    latestProjects("B45", "article/listproject/{page}/json", HttpMethod.Get, listOf(number("page"))),
    tools("B46", "tools/list/json", HttpMethod.Get),
    tutorials("B47", "chapter/547/sublist/json", HttpMethod.Get),
    harmony("B48", "harmony/index/json", HttpMethod.Get),
    popularQuestions("B49", "popular/wenda/json", HttpMethod.Get),
    columns("B50", "popular/column/json", HttpMethod.Get),
    routes("B51", "popular/route/json", HttpMethod.Get),
    mavenPackages("B52", "maven_pom/package/json", HttpMethod.Get),
    mavenSearch("B53", "maven_pom/search/json", HttpMethod.Get, listOf(text("k"))),
}
