/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 阅读页面入口、中文操作文案、表单转换与五个首页的数据来源。
 */
package io.github.asasa868.dusk.samples.compose.reader

/** 五个首页使用独立入口，辅助阅读能力从发现和个人页进入。 */
internal enum class ReaderPage(val title: String) {
    HOME("首页"), TREE("体系"), WX("公众号"), NAVIGATION("导航"), ACCOUNT("我的"),
    SQUARE("广场"), QUESTIONS("问答"), PROJECTS("项目"),
    SEARCH("搜索"), COLLECTIONS("我的收藏"), TOOLS("常用网站"), TODOS("阅读待办"),
    MESSAGES("消息"), COINS("我的积分"), SHARES("私密文章"), DISCOVER("发现"),
    HISTORY("阅读历史"), SETTINGS("阅读设置"), EXPERIMENTS("能力实验"),
}

internal val ReaderPage.sources: List<WanEndpoint> get() = when (this) {
    ReaderPage.HOME -> listOf(WanEndpoint.articles, WanEndpoint.top, WanEndpoint.banners, WanEndpoint.friends, WanEndpoint.hotkeys)
    ReaderPage.TREE -> listOf(WanEndpoint.tree, WanEndpoint.projectTree, WanEndpoint.tutorials)
    ReaderPage.WX -> listOf(WanEndpoint.wxChapters)
    ReaderPage.NAVIGATION -> listOf(WanEndpoint.navigation, WanEndpoint.tools, WanEndpoint.friends)
    ReaderPage.SQUARE -> listOf(WanEndpoint.square, WanEndpoint.ranking)
    ReaderPage.QUESTIONS -> listOf(WanEndpoint.questions, WanEndpoint.popularQuestions)
    ReaderPage.PROJECTS -> listOf(WanEndpoint.latestProjects, WanEndpoint.projectTree)
    ReaderPage.ACCOUNT -> listOf(WanEndpoint.userInfo, WanEndpoint.coinInfo)
    ReaderPage.COLLECTIONS -> listOf(WanEndpoint.collections)
    ReaderPage.TOOLS -> listOf(WanEndpoint.userTools)
    ReaderPage.TODOS -> listOf(WanEndpoint.todos)
    ReaderPage.MESSAGES -> listOf(WanEndpoint.unread, WanEndpoint.read, WanEndpoint.unreadCount)
    ReaderPage.COINS -> listOf(WanEndpoint.coinInfo, WanEndpoint.coins, WanEndpoint.ranking)
    ReaderPage.SHARES -> listOf(WanEndpoint.privateArticles)
    ReaderPage.DISCOVER -> listOf(WanEndpoint.tree, WanEndpoint.navigation, WanEndpoint.wxChapters, WanEndpoint.tools,
        WanEndpoint.tutorials, WanEndpoint.harmony, WanEndpoint.columns, WanEndpoint.routes, WanEndpoint.mavenPackages)
    else -> emptyList()
}

/** 标签描述业务动作，页面不向读者展示接口编号、枚举名或请求体。 */
internal val WanEndpoint.label: String get() = when (this) {
    WanEndpoint.articles -> "最新文章"
    WanEndpoint.banners -> "推荐阅读"
    WanEndpoint.friends -> "推荐网站"
    WanEndpoint.hotkeys -> "热门搜索"
    WanEndpoint.top -> "置顶文章"
    WanEndpoint.tree -> "知识体系"
    WanEndpoint.navigation -> "网站导航"
    WanEndpoint.projectTree -> "项目分类"
    WanEndpoint.projects -> "分类项目"
    WanEndpoint.login -> "登录"
    WanEndpoint.register -> "注册"
    WanEndpoint.logout -> "退出登录"
    WanEndpoint.collections -> "收藏文章"
    WanEndpoint.collect -> "收藏"
    WanEndpoint.addCollection -> "添加站外收藏"
    WanEndpoint.updateCollection -> "编辑收藏"
    WanEndpoint.uncollectOrigin, WanEndpoint.uncollect -> "取消收藏"
    WanEndpoint.userTools -> "我的常用网站"
    WanEndpoint.addTool -> "添加网站"
    WanEndpoint.updateTool -> "编辑网站"
    WanEndpoint.deleteTool -> "删除网站"
    WanEndpoint.search -> "搜索文章"
    WanEndpoint.addTodo -> "添加待办"
    WanEndpoint.updateTodo -> "编辑待办"
    WanEndpoint.deleteTodo -> "删除待办"
    WanEndpoint.doneTodo -> "更改完成状态"
    WanEndpoint.todos -> "待办列表"
    WanEndpoint.ranking -> "积分排行"
    WanEndpoint.coinInfo -> "积分信息"
    WanEndpoint.coins -> "积分明细"
    WanEndpoint.square -> "社区分享"
    WanEndpoint.shares -> "作者分享"
    WanEndpoint.privateArticles -> "私密文章"
    WanEndpoint.deleteShare -> "删除分享"
    WanEndpoint.addShare -> "发布分享"
    WanEndpoint.questions -> "每日问答"
    WanEndpoint.comments -> "查看评论"
    WanEndpoint.userInfo -> "账号信息"
    WanEndpoint.unreadCount -> "未读数量"
    WanEndpoint.unread -> "未读消息"
    WanEndpoint.read -> "已读消息"
    WanEndpoint.wxChapters -> "公众号"
    WanEndpoint.wxArticles -> "公众号文章"
    WanEndpoint.latestProjects -> "最新项目"
    WanEndpoint.tools -> "阅读工具"
    WanEndpoint.tutorials -> "教程"
    WanEndpoint.harmony -> "鸿蒙专区"
    WanEndpoint.popularQuestions -> "热门问答"
    WanEndpoint.columns -> "热门专栏"
    WanEndpoint.routes -> "学习路线"
    WanEndpoint.mavenPackages -> "依赖分类"
    WanEndpoint.mavenSearch -> "搜索依赖"
}

/** 表单固定数据来自选中项，隐藏标识不得由读者误填。 */
internal data class ReaderForm(
    val endpoint: WanEndpoint,
    val fixed: Params = emptyMap(),
    val initial: Map<String, String> = emptyMap(),
    val refresh: ReaderQuery? = null,
)

internal fun fieldLabel(key: String): String = when (key) {
    "username" -> "用户名"
    "password" -> "密码"
    "repassword" -> "确认密码"
    "title" -> "标题"
    "author" -> "作者"
    "link" -> "网页地址"
    "name" -> "名称"
    "content" -> "待办内容"
    "date" -> "日期（年-月-日）"
    "type" -> "分类编号"
    "cid" -> "章节编号"
    "order_type" -> "文章排序（数字）"
    "orderby" -> "待办排序（数字）"
    "priority" -> "优先级（数字）"
    "status" -> "完成状态（零为未完成，一为完成）"
    "id" -> "作者编号"
    "k" -> "关键词"
    else -> "内容"
}

/** 输入校验在界面提交边界进行，数值与字符串不会互相猜测转换。 */
internal fun ReaderForm.parameters(values: Map<String, String>): Params {
    val result = fixed.toMutableMap()
    for (argument in endpoint.arguments.filter { it.key !in fixed }) {
        val value = values[argument.key].orEmpty()
        if (value.isBlank() && argument.optional) continue
        require(value.isNotBlank() || argument.key in setOf("author", "content")) { "请填写${fieldLabel(argument.key)}" }
        result[argument.key] = if (argument.numeric) value.toIntOrNull()
            ?: throw IllegalArgumentException("${fieldLabel(argument.key)}必须为整数") else value
    }
    if (endpoint == WanEndpoint.register) require(result["password"] == result["repassword"]) { "两次密码不一致" }
    if ("link" in result) require(io.github.asasa868.dusk.webview.core.DuskWebViewPolicy().isUrlAllowed(result["link"] as String)) { "请输入有效网页地址" }
    if ("date" in result) require(validTodoDate(result["date"] as String)) { "请输入有效日期" }
    if ("status" in result) require(result["status"] == 0 || result["status"] == 1) { "完成状态只能为零或一" }
    return result
}

private fun validTodoDate(value: String): Boolean {
    if (!Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").matches(value)) return false
    val year = value.substring(0, 4).toInt()
    val month = value.substring(5, 7).toInt()
    val day = value.substring(8, 10).toInt()
    if (year < 1 || month !in 1..12) return false
    val leap = year % 400 == 0 || year % 4 == 0 && year % 100 != 0
    val days = when (month) { 2 -> if (leap) 29 else 28; 4, 6, 9, 11 -> 30; else -> 31 }
    return day in 1..days
}
