/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:35"
 * @version 0.1.0-alpha01
 * @description 调试运行时内部状态，集中保存捕获开关、覆盖值与关闭标记。
 */
package io.github.asasa868.dusk.debug.plugin

import io.github.asasa868.dusk.debug.network.DuskNetworkRecord
import io.github.asasa868.dusk.debug.network.RecordBuffer
import io.github.asasa868.dusk.network.http.DuskNetworkDebugHooks
import kotlinx.coroutines.flow.MutableStateFlow

internal class DebugCore(
    val enabledOnDebugBuild: Boolean,
    val config: DebugConfig,
    val buffer: RecordBuffer?,
    val hooks: DuskNetworkDebugHooks?,
    val lateInstall: Boolean,
) {
    val captureActive = MutableStateFlow(false)
    val baseUrl = MutableStateFlow<String?>(null)
    val flagOverrides = MutableStateFlow<Map<String, String>>(emptyMap())
    val closed = MutableStateFlow(false)
    val emptyRecords = MutableStateFlow<List<DuskNetworkRecord>>(emptyList())
    val allowedBaseUrls: Set<String> = config.allowedBaseUrls.mapNotNull(DebugUrlPolicy::normalize).toSet()

    fun available(): Boolean = enabledOnDebugBuild && !closed.value
}
