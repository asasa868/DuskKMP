/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:38"
 * @version 0.1.0-alpha01
 * @description 调试模块门面，提供网络记录、开关地址覆盖、绑定摘要、本地数据只读查看与诊断导出。
 */
package io.github.asasa868.dusk.debug

import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.plugin.InitializationReport
import io.github.asasa868.dusk.debug.data.DuskDataRow
import io.github.asasa868.dusk.debug.data.DuskDataStoreEntry
import io.github.asasa868.dusk.debug.data.LocalDataRules
import io.github.asasa868.dusk.debug.di.DuskDIBinding
import io.github.asasa868.dusk.debug.network.DuskNetworkRecord
import io.github.asasa868.dusk.debug.plugin.DebugCore
import io.github.asasa868.dusk.debug.plugin.DebugUrlPolicy
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.StateFlow

/** 调试门面；发布构建或禁用配置下所有捕获、枚举与覆盖都保持无效。 */
public class DuskDebug internal constructor(private val core: DebugCore) {
    /** 当前是否处于可用的调试会话。 */
    public val available: Boolean get() = core.available()

    /** 网络捕获是否生效；迟装或无钩子时为假。 */
    public var captureActive: Boolean
        get() = core.available() && core.captureActive.value
        set(value) { if (core.available() && core.hooks != null) core.captureActive.value = value }

    /** 是否因观察器工厂先于插件登记调用而迟装失效。 */
    public val lateInstall: Boolean get() = core.lateInstall

    /** 当前调试覆盖的底板地址，未覆盖时为空。 */
    public val baseUrl: StateFlow<String?> get() = core.baseUrl

    /** 调试许可的底板地址集合。 */
    public val allowedBaseUrls: Set<String> get() = core.allowedBaseUrls

    /** 当前开关覆盖快照。 */
    public fun flagOverrides(): Map<String, String> = core.flagOverrides.value

    /** 网络记录流；禁用时始终为空列表。 */
    public fun records(): StateFlow<List<DuskNetworkRecord>> =
        if (core.available()) core.buffer?.records ?: core.emptyRecords else core.emptyRecords

    /** 清空已有记录。 */
    public fun clearRecords() { if (core.available()) core.buffer?.clear() }

    /** 覆盖或撤销一个运行时开关；禁用时不生效。 */
    public fun overrideFlag(key: String, v: String?) {
        if (!core.available()) return
        require(key.isNotBlank()) { "开关键不能为空" }
        core.flagOverrides.update { if (v == null) it - key else it + (key to v) }
        core.config.flags?.override(key, v)
    }

    /** 设置调试底板地址；只接受显式许可列表中的来源，失败不改动当前值。 */
    public fun setBaseUrl(url: String): Outcome<Unit> {
        if (!core.available()) return Outcome.Unsupported("debug.baseUrl", "debug_disabled")
        val normalized = DebugUrlPolicy.normalize(url)
            ?: return Outcome.Failure(DuskFailure("调试地址无效", "debug_base_url_invalid"))
        if (!DebugUrlPolicy.allowed(normalized, core.allowedBaseUrls)) {
            return Outcome.Failure(DuskFailure("调试地址不在许可列表", "debug_base_url_not_allowed"))
        }
        core.baseUrl.value = normalized
        return Outcome.Value(Unit)
    }

    /** 清除底板地址覆盖，后续请求恢复原地址。 */
    public fun clearBaseUrl() { if (core.available()) core.baseUrl.value = null }

    /** 返回当前依赖注入绑定摘要，不触发惰性创建。 */
    public fun diBindings(): List<DuskDIBinding> {
        if (!core.available()) return emptyList()
        return core.config.di?.snapshot()?.map { DuskDIBinding(it.name, it.scope, it.tag, it.kind) }.orEmpty()
    }

    /** 返回宿主初始化快照；未提供宿主或禁用时为空。 */
    public fun initializationSnapshot(): InitializationReport? =
        if (core.available()) core.config.host?.initializationSnapshot() else null

    /** 已登记的键值仓名称；禁用时为空。 */
    public fun dataStoreNames(): List<String> = if (core.available()) core.config.storage?.names().orEmpty() else emptyList()

    /** 已登记键值仓的脱敏条目；敏感键掩码，二进制值只保留大小。 */
    public fun dataStoreEntries(name: String): List<DuskDataStoreEntry> {
        if (!core.available()) return emptyList()
        return core.config.storage?.snapshot(name)?.entries?.sortedBy { it.key }?.map { (key, value) ->
            LocalDataRules.entry(key, value)
        }.orEmpty()
    }

    /** 已登记数据库名称；禁用时为空。 */
    public fun roomDatabaseNames(): List<String> =
        if (core.available()) core.config.databaseRegistry?.names().orEmpty() else emptyList()

    /** 已打开数据库实际使用的存储引擎。 */
    public fun databaseKind(db: String): String? =
        if (core.available()) core.config.databaseRegistry?.opened(db)?.kind else null

    /** 已打开数据库的业务表；排除系统表且只接受已登记数据库。 */
    public fun roomTables(db: String): List<String> {
        if (!core.available()) return emptyList()
        val registry = core.config.databaseRegistry ?: return emptyList()
        if (db !in registry.names()) return emptyList()
        return registry.opened(db)?.tables()?.filterNot(LocalDataRules::isSystemTable)?.sorted().orEmpty()
    }

    /** 读取业务表行并脱敏；表名必须来自已枚举表，行数上限 500。 */
    public suspend fun rows(db: String, table: String, limit: Int = 100): List<DuskDataRow> {
        if (!core.available()) return emptyList()
        val registry = core.config.databaseRegistry ?: return emptyList()
        if (db !in registry.names() || LocalDataRules.isSystemTable(table)) return emptyList()
        val handle = registry.opened(db) ?: when (val opened = registry.open(db)) {
            is Outcome.Value -> opened.value
            else -> return emptyList()
        }
        val allowed = handle.tables().filterNot(LocalDataRules::isSystemTable)
        if (table !in allowed) return emptyList()
        val data = handle.rows(table, limit.coerceIn(1, 500)) ?: return emptyList()
        return data.rows.take(limit.coerceIn(1, 500)).map { LocalDataRules.row(data.columns, it, data.binaryColumns) }
    }

    /** 导出仅含结构计数与脱敏诊断的文本，禁止包含任何值、头或正文。 */
    public fun exportDiagnostics(): String = buildString {
        appendLine("DuskKMP debug diagnostics")
        if (!core.available()) {
            appendLine("enabled=false")
            appendLine("captureActive=false")
            appendLine("lateInstall=false")
            appendLine("network.records=0")
            appendLine("dataStores=")
            appendLine("databases=")
            appendLine("di.bindings=0")
            appendLine("flags.overrides=0")
            appendLine("baseUrl.override=false")
            return@buildString
        }
        val items = records().value
        appendLine("enabled=true")
        appendLine("captureActive=" + captureActive)
        appendLine("lateInstall=" + lateInstall)
        appendLine("network.records=" + items.size)
        appendLine("network.statuses=" + items.groupingBy { it.status.toString() }.eachCount().entries
            .sortedBy { it.key }.joinToString(",") { it.key + ":" + it.value })
        appendLine("network.kinds=" + items.groupingBy { it.bodyKind }.eachCount().entries
            .sortedBy { it.key }.joinToString(",") { it.key + ":" + it.value })
        appendLine("dataStores=" + dataStoreNames().joinToString(",") { name -> name + ":" + dataStoreEntries(name).size })
        appendLine("databases=" + roomDatabaseNames().joinToString(",") { db -> db + ":" + roomTables(db).size })
        appendLine("di.bindings=" + diBindings().size)
        appendLine("flags.overrides=" + flagOverrides().size)
        appendLine("baseUrl.override=" + (baseUrl.value != null))
    }

    internal fun detach() {
        if (core.closed.value) return
        core.captureActive.value = false
        core.closed.value = true
        core.buffer?.clear()
        core.hooks?.release()
        core.baseUrl.value = null
        core.flagOverrides.value.keys.forEach { core.config.flags?.override(it, null) }
        core.flagOverrides.value = emptyMap()
    }
}
