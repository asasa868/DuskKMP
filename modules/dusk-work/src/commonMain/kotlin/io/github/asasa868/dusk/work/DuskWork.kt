/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 统一调度入口，关闭运行时保留尚未完成的任务。
 */
package io.github.asasa868.dusk.work

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.work.operation.*
import io.github.asasa868.dusk.work.download.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import io.github.asasa868.dusk.work.runtime.*

public class DuskWork internal constructor(private val runtime: DuskWorkRuntime) {
    public fun cancel(id: String): Unit = runtime.cancel(id)
    public fun cancelAll(): Unit = runtime.cancel(null)
    public fun observe(id: String): Flow<WorkState> = runtime.observe(id)
    public fun registerHandler(id: String, handler: DuskOperationHandler): Unit = runtime.register(id, handler)
    public val pendingOperations: Flow<List<DuskPendingOperation>> get() = runtime.pending
    public suspend fun enqueueOperation(req: DuskOperationRequest): Outcome<WorkId> = runtime.enqueue(req)
    public suspend fun enqueueDownload(req: DuskDownloadRequest): Outcome<WorkId> = runtime.enqueue(
        DuskOperationRequest(req.partId, "download", Json.encodeToString(req)), true, req.unmetered,
    )
}
