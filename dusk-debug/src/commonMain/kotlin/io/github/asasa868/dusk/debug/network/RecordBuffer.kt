/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:20"
 * @version 0.1.0-alpha01
 * @description 脱敏后的网络记录模型与有界环形缓冲，只保存元数据与受控文本预览。
 */
package io.github.asasa868.dusk.debug.network

import kotlinx.coroutines.flow.*

/** 单条网络记录；地址、头和预览在入缓冲前已完成脱敏。 */
public data class DuskNetworkRecord(
    public val id: Long = 0,
    public val method: String,
    public val url: String,
    public val status: Int,
    public val durationMillis: Long,
    public val contentType: String? = null,
    public val contentEncoding: String? = null,
    public val requestHeaders: Map<String, List<String>> = emptyMap(),
    public val responseHeaders: Map<String, List<String>> = emptyMap(),
    public val requestBytes: Long? = null,
    public val responseBytes: Long? = null,
    public val bodyKind: String = "omitted",
    public val preview: String? = null,
    public val error: String? = null,
    public val timestampMillis: Long = 0,
)

/** 兼容方案草案中的短名称。 */
public typealias NetworkRecord = DuskNetworkRecord

/** 容量有界的环形记录缓冲；写满后淘汰最旧记录，快照互不影响。 */
public class RecordBuffer(public val capacity: Int = 200) {
    init { require(capacity in 1..10_000) { "调试记录容量必须在 1 到 10000 之间" } }

    private val state = MutableStateFlow<List<DuskNetworkRecord>>(emptyList())
    public val records: StateFlow<List<DuskNetworkRecord>> = state.asStateFlow()

    /** 追加记录并分配递增编号，超过容量时淘汰最旧项。 */
    public fun add(record: DuskNetworkRecord) { addIf(record) { true } }

    /** 关闭与响应并发时，每次尝试发布都重新检查捕获状态。 */
    internal fun addIf(record: DuskNetworkRecord, active: () -> Boolean) {
        state.update { current ->
            if (!active()) return@update current
            val id = (current.lastOrNull()?.id ?: 0L) + 1L
            buildList(minOf(capacity, current.size + 1)) {
                if (current.size == capacity) addAll(current.subList(1, current.size)) else addAll(current)
                add(record.copy(id = id))
            }
        }
    }

    /** 当前快照副本。 */
    public fun snapshot(): List<DuskNetworkRecord> = state.value.toList()

    /** 清空缓冲并重新计数。 */
    public fun clear() { state.value = emptyList() }
}
