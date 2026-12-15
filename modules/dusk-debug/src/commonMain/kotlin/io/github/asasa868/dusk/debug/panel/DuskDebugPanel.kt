/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:42"
 * @version 0.1.0-alpha01
 * @description Compose 调试面板与本地数据分区，只展示脱敏快照、绑定、记录和受限行。
 */
package io.github.asasa868.dusk.debug.panel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.debug.DuskDebug
import io.github.asasa868.dusk.debug.data.DuskDataRow
import io.github.asasa868.dusk.debug.data.DuskDataStoreEntry
import kotlinx.coroutines.CancellationException

/** 本地存储与业务表只读分区；不提供任意 SQL 或未登记数据源入口。 */
@Composable
public fun DuskDebugLocalDataSection(debug: DuskDebug) {
    val available = debug.available
    Text("本地数据", style = MaterialTheme.typography.titleMedium)
    if (!available) {
        Text("调试未启用")
        return
    }
    val stores = debug.dataStoreNames()
    if (stores.isEmpty()) Text("尚无已登记键值仓") else {
        stores.forEach { name ->
            val entries: List<DuskDataStoreEntry> = debug.dataStoreEntries(name)
            Text("键值仓 $name（${entries.size} 条，敏感键已掩码，二进制仅大小）", style = MaterialTheme.typography.titleSmall)
            entries.take(20).forEach { entry ->
                val value = when {
                    entry.masked -> "***"
                    entry.binary -> "<binary:${entry.sizeBytes} bytes>"
                    else -> entry.value.orEmpty()
                }
                Text("  ${entry.key} = $value")
            }
        }
    }
    val databases = debug.roomDatabaseNames()
    if (databases.isEmpty()) Text("尚无已登记数据库") else {
        var selection by remember { mutableStateOf<Pair<String, String>?>(null) }
        var rows by remember { mutableStateOf<List<DuskDataRow>>(emptyList()) }
        var error by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(selection) {
            val current = selection
            error = null
            rows = if (current == null) emptyList() else runCatching { debug.rows(current.first, current.second, 100) }
                .onFailure { if (it is CancellationException) throw it else error = "读取失败" }.getOrDefault(emptyList())
        }
        databases.forEach { db ->
            val tables = debug.roomTables(db)
            val kind = when (debug.databaseKind(db)) {
                "sqlite" -> "桌面数据库"
                "object_store" -> "网页对象仓"
                "room" -> "安卓数据库"
                else -> "数据库"
            }
            Text("$kind $db", style = MaterialTheme.typography.titleSmall)
            Text("  业务表：" + if (tables.isEmpty()) "无" else tables.joinToString(", "))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tables.take(8).forEach { table ->
                    TextButton(onClick = { selection = db to table }) { Text(table) }
                }
            }
        }
        Text("行数上限 500，敏感列默认掩码，二进制列仅显示大小")
        error?.let { Text(it) }
        val current = selection
        if (current != null) {
            Text("${current.first}.${current.second} 前 ${rows.size} 行")
            rows.take(20).forEach { row ->
                val text = row.columns.mapIndexed { index, column ->
                    val value = row.values.getOrNull(index)
                    val shown = when {
                        column in row.maskedColumns -> "***"
                        else -> value ?: "null"
                    }
                    "$column=$shown"
                }.joinToString(" | ")
                Text(text)
            }
        }
    }
}

/** 调试面板：初始化快照、依赖注入绑定、网络记录、开关地址覆盖与本地数据。 */
@Composable
public fun DuskDebugPanel(debug: DuskDebug) {
    if (!debug.available) return
    val records by debug.records().collectAsState()
    val baseUrl by debug.baseUrl.collectAsState()
    var capture by remember { mutableStateOf(debug.captureActive) }
    var flagKey by remember { mutableStateOf("") }
    var flagValue by remember { mutableStateOf("") }
    var draftUrl by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var overrides by remember { mutableStateOf(debug.flagOverrides()) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Dusk 调试面板", style = MaterialTheme.typography.titleLarge)
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("网络捕获：${if (capture) "开启" else "关闭"}")
            Switch(checked = capture, onCheckedChange = { debug.captureActive = it; capture = debug.captureActive })
            Text(if (debug.lateInstall) "迟装未生效" else if (debug.captureActive) "启动期已登记" else "等待登记")
        }
        Text("初始化快照", style = MaterialTheme.typography.titleMedium)
        val snapshot = debug.initializationSnapshot()
        if (snapshot == null) Text("尚无宿主快照") else {
            Text("阶段：${snapshot.phase}；回滚失败：${snapshot.rollbackFailedKeys.size}")
            snapshot.entries.forEach { entry ->
                Text("  ${entry.key} · ${entry.source} · ${entry.stage} · ${entry.process} · ${entry.state}" +
                    (entry.errorCode?.let { " · $it" } ?: ""))
            }
        }
        Text("依赖注入绑定", style = MaterialTheme.typography.titleMedium)
        val bindings = debug.diBindings()
        if (bindings.isEmpty()) Text("尚无绑定") else bindings.forEach { binding ->
            Text("  ${binding.name} · ${binding.scope} · ${binding.tag.ifEmpty { "-" }} · ${binding.kind}")
        }
        Text("网络记录（${records.size} 条）", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { debug.clearRecords() }) { Text("清空记录") }
        }
        records.takeLast(10).forEach { record ->
            Text("  #${record.id} ${record.method} ${record.url} → ${record.status} · ${record.bodyKind}" +
                (record.preview?.let { " · " + it.take(80) } ?: ""))
        }
        Text("开关覆盖", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(flagKey, { flagKey = it }, modifier = Modifier.weight(1f), label = { Text("键") }, singleLine = true)
            OutlinedTextField(flagValue, { flagValue = it }, modifier = Modifier.weight(1f), label = { Text("值") }, singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                if (flagKey.isNotBlank()) {
                    debug.overrideFlag(flagKey, flagValue.ifEmpty { null })
                    overrides = debug.flagOverrides()
                }
            }) { Text("应用开关") }
            OutlinedButton(onClick = { if (flagKey.isNotBlank()) { debug.overrideFlag(flagKey, null); overrides = debug.flagOverrides() } }) {
                Text("撤销开关")
            }
        }
        Text("当前覆盖：" + if (overrides.isEmpty()) "无" else overrides.entries.joinToString(",") { it.key + "=" + it.value })
        Text("底板地址覆盖", style = MaterialTheme.typography.titleMedium)
        Text("许可来源：" + if (debug.allowedBaseUrls.isEmpty()) "无" else debug.allowedBaseUrls.joinToString(", "))
        Text("当前地址：" + (baseUrl ?: "未覆盖"))
        OutlinedTextField(draftUrl, { draftUrl = it }, label = { Text("调试地址") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                message = when (val outcome = debug.setBaseUrl(draftUrl)) {
                    is Outcome.Value -> "已应用，仅影响后续请求"
                    is Outcome.Failure -> "拒绝：" + outcome.failure.code
                    is Outcome.Unsupported -> "不可用：" + outcome.reason
                }
            }) { Text("应用地址") }
            OutlinedButton(onClick = { debug.clearBaseUrl(); message = "已清除覆盖" }) { Text("清除地址") }
        }
        if (message.isNotEmpty()) Text(message)
        HorizontalDivider()
        DuskDebugLocalDataSection(debug)
        Button(onClick = { message = debug.exportDiagnostics().take(200) }) { Text("预览诊断摘要") }
    }
}
