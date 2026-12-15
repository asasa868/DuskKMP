/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:32"
 * @version 0.1.0-alpha01
 * @description 跨进程和页面重开后核对持久化请求与实际执行次数。
 */
package io.github.asasa868.dusk.samples.compose

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.work.operation.*
import io.github.asasa868.dusk.work.download.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import io.github.asasa868.dusk.work.runtime.*
import io.github.asasa868.dusk.storage.plugin.*
import io.github.asasa868.dusk.notification.channel.*
import io.github.asasa868.dusk.network.transfer.Progress
import io.github.asasa868.dusk.work.notification.DuskWorkNotifications

public suspend fun workJourney(location: StorageLocation, online: StateFlow<Boolean?>, save: Boolean): Unit = coroutineScope {
    val storage = StorageRuntime(location)
    val store = storage.store("m6")
    val runtime = DuskWorkRuntime(WorkConfig(store, online), this)
    val work = runtime.work
    val req = DuskOperationRequest("sync", "save", "persisted")
    try {
        if (save) {
            check(online.value == false)
            val one = work.enqueueOperation(req)
            check(one is Outcome.Value && one == work.enqueueOperation(req))
            check(work.pendingOperations.first().single().id == one.value)
            println("DuskM6 saved=" + one.value)
        } else {
            val id = work.pendingOperations.first().single().id
            check(work.enqueueOperation(req) == Outcome.Value(id))
            var calls = 0
            work.registerHandler("save") { calls++; it == req }
            println("DuskM6 reopened=$id online=" + online.value)
            withTimeout(60000) { work.observe(id).first { it == WorkState.SUCCEEDED } }
            check(calls == 1 && work.pendingOperations.first().isEmpty())
            check(notificationChannels().ensureDefaults().values.all { it is Outcome.Unsupported })
            val progress = DuskWorkNotifications()
            try { check(progress.show(id, Progress(1, 2)) is Outcome.Value) } finally { progress.cancel(id) }
            println("DuskM6 restored=$id calls=$calls")
        }
    } finally { runtime.close(); storage.close() }
    println("DuskM6 complete")
}
