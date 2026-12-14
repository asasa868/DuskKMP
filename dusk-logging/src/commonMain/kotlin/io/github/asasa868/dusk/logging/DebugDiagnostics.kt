package io.github.asasa868.dusk.logging

import io.github.asasa868.dusk.core.DuskDiagnostic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** 可选的进程内诊断缓冲，只保存诊断协议中的白名单字段；并发读写无锁且不会丢结构。 */
public class DebugDiagnostics(
    public val enabled: Boolean = false,
    public val capacity: Int = 128,
) {
    private val records = MutableStateFlow<List<DuskDiagnostic>>(emptyList())

    init {
        require(capacity > 0) { "诊断容量必须大于零" }
    }

    /** 禁用时忽略输入；启用时仅保留最近的有限条目，超出容量按最旧优先淘汰。 */
    public fun record(diagnostic: DuskDiagnostic) {
        if (!enabled) return
        val snapshot = diagnostic.copy()
        records.update { current ->
            if (current.size < capacity) current + snapshot
            else current.drop(current.size - capacity + 1) + snapshot
        }
    }

    /** 返回当前条目的不可变快照；调用方修改返回值不影响内部状态。 */
    public fun snapshot(): List<DuskDiagnostic> = records.value

    /** 丢弃所有已保存的诊断。 */
    public fun clear() {
        records.value = emptyList()
    }
}
