/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 五个首页与阅读、搜索、账号、收藏、待办、消息和辅助页面的真实界面。
 */
package io.github.asasa868.dusk.samples.compose.reader

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.asasa868.dusk.webview.core.DuskSafeWebView
import io.github.asasa868.dusk.webview.core.DuskWebViewHooks
import io.github.asasa868.dusk.webview.core.DuskWebViewPolicy
import io.github.asasa868.dusk.webview.core.DuskWebViews
import io.github.asasa868.dusk.webview.core.WebViewCallbacks
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** 页面切换取消旧读取，所有写入由明确按钮和确认表单触发。 */
@Composable
internal fun ReaderScreen(
    presenter: ReaderPresenter, state: ReaderState, dark: Boolean, setDark: (Boolean) -> Unit,
    preferenceError: String?,
) {
    var page by remember(presenter) { mutableStateOf(ReaderPage.HOME) }
    var form by remember(presenter) { mutableStateOf<ReaderForm?>(null) }
    var keyword by remember(presenter) { mutableStateOf("") }
    var dependencySearch by remember(page) { mutableStateOf(false) }
    LaunchedEffect(page) {
        presenter.leavePage()
        page.sources.firstOrNull()?.let { endpoint -> presenter.load(endpoint, firstParams(endpoint)) }
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("暮光阅读", style = MaterialTheme.typography.headlineMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            listOf(ReaderPage.HOME, ReaderPage.TREE, ReaderPage.WX, ReaderPage.NAVIGATION, ReaderPage.ACCOUNT).forEach { target ->
                TextButton(onClick = { presenter.closeOriginal(); page = target }) { Text(if (page == target) "• ${target.title}" else target.title) }
            }
        }
        val original = state.original
        if (original != null) {
            ReaderOriginal(original, presenter::closeOriginal)
            return@Column
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            if (page !in listOf(ReaderPage.HOME, ReaderPage.TREE, ReaderPage.WX, ReaderPage.NAVIGATION, ReaderPage.ACCOUNT)) {
                TextButton(onClick = { page = ReaderPage.HOME }) { Text("返回首页") }
            }
            TextButton(onClick = { page = ReaderPage.SEARCH }) { Text("搜索") }
            TextButton(onClick = { page = ReaderPage.DISCOVER }) { Text("发现") }
            TextButton(onClick = { page = ReaderPage.HISTORY }) { Text("历史") }
            listOf(ReaderPage.SQUARE, ReaderPage.QUESTIONS, ReaderPage.PROJECTS).forEach { target ->
                TextButton(onClick = { page = target }) { Text(target.title) }
            }
        }
        Text(page.title, style = MaterialTheme.typography.titleLarge)
        if (state.sessionExpired) {
            Text("登录已过期，私有内容已清理")
            Button(onClick = { form = ReaderForm(WanEndpoint.login) }) { Text("重新登录") }
        }
        state.notice?.let { Text(it) }
        if (page == ReaderPage.SETTINGS) {
            Row { Text("深色阅读"); Switch(checked = dark, onCheckedChange = setDark) }
            preferenceError?.let { Text(it) }
            Text("主题和阅读历史保存在当前设备；密码不会保存在阅读设置中。")
            Button(onClick = presenter::clearHistory) { Text("清空阅读历史") }
        } else if (page == ReaderPage.HISTORY) {
            if (state.history.isEmpty()) Text("还没有阅读记录")
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.history, key = { it.link }) { record ->
                    Card(Modifier.fillMaxWidth()) {
                        TextButton(onClick = { presenter.open(ReaderItem(record.title, link = record.link)) }) { Text(record.title) }
                    }
                }
            }
        } else {
            if (page == ReaderPage.ACCOUNT) {
                Text(state.account?.let { "当前账号：$it" } ?: "尚未确认登录状态")
                ReaderButtonRow {
                    if (state.account == null) {
                        Button(onClick = { form = ReaderForm(WanEndpoint.login) }, enabled = !state.loading) { Text("登录") }
                        OutlinedButton(onClick = { form = ReaderForm(WanEndpoint.register) }, enabled = !state.loading) { Text("注册") }
                    } else OutlinedButton(onClick = { form = ReaderForm(WanEndpoint.logout) }, enabled = !state.loading) { Text("退出登录") }
                }
                ReaderButtonRow {
                    listOf(ReaderPage.COLLECTIONS, ReaderPage.TOOLS, ReaderPage.TODOS, ReaderPage.MESSAGES, ReaderPage.COINS, ReaderPage.SHARES, ReaderPage.SETTINGS, ReaderPage.EXPERIMENTS).forEach { target ->
                        TextButton(onClick = { page = target }) { Text(target.title) }
                    }
                    TextButton(enabled = !state.loading, onClick = {
                        val fixed = state.accountId?.let { mapOf("page" to 1, "id" to it) } ?: mapOf("page" to 1)
                        form = ReaderForm(WanEndpoint.shares, fixed = fixed)
                    }) { Text("我的分享") }
                }
            }
            if (page == ReaderPage.SEARCH) {
                OutlinedTextField(keyword, { keyword = it }, label = { Text("输入关键词") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                ReaderButtonRow {
                    Text("搜索依赖"); Switch(dependencySearch, { dependencySearch = it })
                    Button(enabled = keyword.isNotBlank() && !state.loading, onClick = {
                        val endpoint = if (dependencySearch) WanEndpoint.mavenSearch else WanEndpoint.search
                        presenter.load(endpoint, firstParams(endpoint) + ("k" to keyword.trim()))
                    }) { Text("搜索") }
                }
            }
            if (page == ReaderPage.EXPERIMENTS) {
                val embedding = remember { DuskWebViews.embedding() }
                Text(if (embedding.available) "当前宿主支持原文嵌入" else embedding.reason ?: "当前宿主使用外部浏览器阅读")
                Text("连接诊断会实际读取最新文章；失败时检查服务可达性，网页端还需允许跨域或使用同源代理。")
                Button(enabled = !state.loading, onClick = { presenter.load(WanEndpoint.articles, mapOf("page" to 0)) }) { Text("检查阅读连接") }
            }
            ReaderButtonRow {
                page.sources.forEach { endpoint ->
                    OutlinedButton(enabled = !state.loading, onClick = { presenter.load(endpoint, firstParams(endpoint)) }) { Text(endpoint.label) }
                }
            }
            ReaderButtonRow {
                val add = when (page) {
                    ReaderPage.COLLECTIONS -> WanEndpoint.addCollection
                    ReaderPage.TOOLS -> WanEndpoint.addTool
                    ReaderPage.TODOS -> WanEndpoint.addTodo
                    else -> null
                }
                if (add != null) Button(enabled = !state.loading, onClick = {
                    form = ReaderForm(add, initial = if (add == WanEndpoint.addTodo) mapOf("type" to "0", "priority" to "0") else emptyMap(), refresh = state.query)
                }) { Text(add.label) }
                if (page == ReaderPage.SQUARE) TextButton(enabled = !state.loading, onClick = {
                    form = ReaderForm(WanEndpoint.shares, fixed = mapOf("page" to 1))
                }) { Text("查看作者分享") }
                if (page == ReaderPage.SQUARE) TextButton(enabled = !state.loading, onClick = {
                    form = ReaderForm(WanEndpoint.addShare, refresh = state.query)
                }) { Text("发布分享") }
                state.query?.takeIf { it.endpoint == WanEndpoint.wxArticles }?.let { query ->
                    TextButton(enabled = !state.loading, onClick = {
                        form = ReaderForm(WanEndpoint.wxArticles, fixed = query.params - "k" + ("page" to 1))
                    }) { Text("在本公众号内搜索") }
                }
                if (page == ReaderPage.TODOS) TextButton(enabled = !state.loading, onClick = {
                    form = ReaderForm(WanEndpoint.todos, fixed = mapOf("page" to 1), initial = mapOf("orderby" to "4"))
                }) { Text("筛选待办") }
                state.query?.takeIf { it.endpoint == WanEndpoint.articles }?.let { query ->
                    TextButton(enabled = !state.loading, onClick = {
                        form = ReaderForm(WanEndpoint.articles, fixed = mapOf("page" to 0),
                            initial = (query.params - "page").mapValues { it.value.toString() })
                    }) { Text("筛选文章") }
                }
                state.query?.let { query ->
                    TextButton(enabled = !state.loading, onClick = { presenter.load(query.endpoint, query.params.let {
                        if ("page" in it) it + ("page" to query.endpoint.firstPage) else it
                    }) }) { Text("刷新") }
                }
            }
            if (state.loading) {
                ReaderButtonRow { CircularProgressIndicator(); TextButton(onClick = presenter::cancel) { Text("取消请求") } }
            }
            state.failure?.let { failure ->
                Text(failure.message, color = MaterialTheme.colorScheme.error)
                failure.httpStatus?.let { Text("服务状态：$it") }
                if (failure.kind != WanResult.Kind.SESSION && state.query?.endpoint?.readOnly == true) {
                    TextButton(onClick = presenter::retry, enabled = !state.loading) { Text("重试读取") }
                }
            }
            val hasSource = page.sources.isNotEmpty() || page in listOf(ReaderPage.SEARCH, ReaderPage.EXPERIMENTS)
            if (hasSource && !state.loading && state.failure == null && state.items.isEmpty()) Text("暂无内容")
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.items) { item ->
                    ReaderContentCard(item, state.query?.endpoint, state.loading, presenter, { form = it }, state.query) { keyword = it; page = ReaderPage.SEARCH }
                }
                if (state.nextPage != null && !state.exhausted) item {
                    Button(enabled = !state.loading && state.failure == null, onClick = presenter::next) { Text("加载更多") }
                }
                if (state.exhausted && state.items.isNotEmpty()) item { Text("已显示全部内容") }
            }
        }
    }
    form?.let { current -> ReaderFormDialog(current, state.loading, { form = null }) { params ->
        if (current.endpoint.readOnly) presenter.load(current.endpoint, params)
        else presenter.submit(current.endpoint, params, current.refresh)
        form = null
    } }
}

@Composable
private fun ReaderButtonRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

private fun firstParams(endpoint: WanEndpoint): Params = if (endpoint.arguments.any { it.key == "page" }) mapOf("page" to endpoint.firstPage) else emptyMap()

@Composable
private fun ReaderContentCard(
    item: ReaderItem, source: WanEndpoint?, loading: Boolean, presenter: ReaderPresenter, showForm: (ReaderForm) -> Unit,
    query: ReaderQuery?, search: (String) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium)
            if (item.subtitle.isNotBlank()) Text(item.subtitle)
            ReaderButtonRow {
                if (item.link.isNotBlank()) TextButton(onClick = { presenter.open(item) }) { Text("阅读原文") }
                val id = item.id
                if (source == WanEndpoint.hotkeys) TextButton(onClick = { search(item.title) }) { Text("搜索相关文章") }
                if (id != null) {
                    val categoryEndpoint = when (source) {
                        WanEndpoint.projectTree -> WanEndpoint.projects
                        WanEndpoint.tree, WanEndpoint.tutorials -> WanEndpoint.articles
                        WanEndpoint.wxChapters -> WanEndpoint.wxArticles
                        else -> null
                    }
                    if (categoryEndpoint != null) TextButton(enabled = !loading, onClick = {
                        val key = if (categoryEndpoint == WanEndpoint.wxArticles) "id" else "cid"
                        presenter.load(categoryEndpoint, firstParams(categoryEndpoint) + (key to id))
                    }) { Text("查看文章") }
                    if (source == WanEndpoint.questions || source == WanEndpoint.popularQuestions) TextButton(enabled = !loading, onClick = {
                        presenter.load(WanEndpoint.comments, mapOf("id" to id))
                    }) { Text("查看评论") }
                    if (source in articleSources && item.link.isNotBlank()) {
                        val collected = (item.raw["collect"] as? JsonPrimitive)?.booleanOrNull == true
                        val endpoint = if (collected) WanEndpoint.uncollectOrigin else WanEndpoint.collect
                        TextButton(enabled = !loading, onClick = { showForm(ReaderForm(endpoint, mapOf("id" to id), refresh = query)) }) { Text(endpoint.label) }
                    }
                    if (source == WanEndpoint.collections) {
                        TextButton(enabled = !loading, onClick = { showForm(ReaderForm(WanEndpoint.uncollect,
                            mapOf("id" to id, "originId" to (item.raw.int("originId") ?: -1)), refresh = query)) }) { Text("取消收藏") }
                        if ((item.raw.int("originId") ?: -1) == -1) TextButton(enabled = !loading, onClick = {
                            showForm(ReaderForm(WanEndpoint.updateCollection, mapOf("id" to id),
                                mapOf("title" to item.title, "author" to item.raw.text("author"), "link" to item.link), query))
                        }) { Text("编辑") }
                    }
                    if (source == WanEndpoint.userTools) {
                        TextButton(enabled = !loading, onClick = { showForm(ReaderForm(WanEndpoint.updateTool, mapOf("id" to id), mapOf("name" to item.title, "link" to item.link), query)) }) { Text("编辑") }
                        TextButton(enabled = !loading, onClick = { showForm(ReaderForm(WanEndpoint.deleteTool, mapOf("id" to id), refresh = query)) }) { Text("删除") }
                    }
                    if (source == WanEndpoint.todos) {
                        TextButton(enabled = !loading, onClick = {
                            showForm(ReaderForm(WanEndpoint.updateTodo, mapOf("id" to id), mapOf(
                                "title" to item.title, "content" to item.raw.text("content"), "date" to item.raw.text("dateStr"),
                                "status" to item.raw.text("status"), "type" to item.raw.text("type"), "priority" to item.raw.text("priority"),
                            ), query))
                        }) { Text("编辑") }
                        TextButton(enabled = !loading, onClick = { showForm(ReaderForm(WanEndpoint.doneTodo,
                            mapOf("id" to id, "status" to if (item.raw.int("status") == 1) 0 else 1), refresh = query)) }) { Text(if (item.raw.int("status") == 1) "恢复待办" else "标为完成") }
                        TextButton(enabled = !loading, onClick = { showForm(ReaderForm(WanEndpoint.deleteTodo, mapOf("id" to id), refresh = query)) }) { Text("删除") }
                    }
                    if (source == WanEndpoint.shares && query?.params?.get("id") == presenter.state.value.accountId) TextButton(enabled = !loading, onClick = {
                        showForm(ReaderForm(WanEndpoint.deleteShare, mapOf("id" to id), refresh = query))
                    }) { Text("删除分享") }
                }
            }
        }
    }
}

private val articleSources = setOf(WanEndpoint.articles, WanEndpoint.top, WanEndpoint.projects, WanEndpoint.search,
    WanEndpoint.square, WanEndpoint.shares, WanEndpoint.privateArticles, WanEndpoint.questions, WanEndpoint.wxArticles, WanEndpoint.latestProjects)

@Composable
private fun ReaderFormDialog(form: ReaderForm, busy: Boolean, dismiss: () -> Unit, submit: (Params) -> Unit) {
    var values by remember(form) { mutableStateOf(form.initial + form.endpoint.arguments.filter { it.key !in form.initial && it.default != null }.associate { it.key to it.default.toString() }) }
    var error by remember(form) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = dismiss, title = { Text(form.endpoint.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val fields = form.endpoint.arguments.filter { it.key !in form.fixed }
                if (fields.isEmpty()) Text("确认执行${form.endpoint.label}？")
                fields.forEach { field ->
                    OutlinedTextField(
                        value = values[field.key].orEmpty(), onValueChange = { values = values + (field.key to it) },
                        label = { Text(fieldLabel(field.key) + if (field.optional) "（可不填）" else "") },
                        singleLine = field.key != "content",
                        visualTransformation = if (field.key == "password" || field.key == "repassword") PasswordVisualTransformation() else VisualTransformation.None,
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button(enabled = !busy, onClick = {
            try { submit(form.parameters(values)) } catch (failure: IllegalArgumentException) { error = failure.message }
        }) { Text("确认") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
    )
}

/** 嵌入不可用或加载失败时提供真实的外部浏览器入口。 */
@Composable
private fun ReaderOriginal(record: ReadingRecord, back: () -> Unit) {
    var error by remember(record.link) { mutableStateOf<String?>(null) }
    val uriHandler = LocalUriHandler.current
    Text(record.title, style = MaterialTheme.typography.titleLarge)
    Row {
        TextButton(onClick = back) { Text("返回列表") }
        TextButton(onClick = {
            try { uriHandler.openUri(record.link) } catch (_: Exception) { error = "无法打开外部浏览器" }
        }) { Text("在浏览器中打开") }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    DuskSafeWebView(
        record.link, remember { DuskWebViewPolicy() }, remember { DuskWebViewHooks() },
        Modifier.fillMaxWidth().height(480.dp),
        callbacks = WebViewCallbacks(onError = { error = "原文加载失败，可使用外部浏览器" },
            onBlocked = { error = "原文地址已被安全策略阻止" }, onTimeout = { error = "原文加载超时" },
            onCrash = { error = "阅读内核已停止，可使用外部浏览器" },
            onEmbeddingUnavailable = { error = it.reason ?: "此站点无法嵌入，可使用外部浏览器" }),
    )
}
