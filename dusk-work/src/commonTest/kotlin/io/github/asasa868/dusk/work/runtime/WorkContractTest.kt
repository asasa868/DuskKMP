/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 核对平台行为、边界和拒绝原因。
 */
package io.github.asasa868.dusk.work.runtime

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.work.operation.*
import io.github.asasa868.dusk.work.download.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import io.github.asasa868.dusk.work.notification.*
import io.github.asasa868.dusk.network.transfer.Progress
import io.github.asasa868.dusk.storage.keyvalue.MemoryObservableStore
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class WorkContractTest {
    @Test fun cancelAndObserve() = runTest {
        val runtime = DuskWorkRuntime(WorkConfig(MemoryObservableStore(), MutableStateFlow(false)), this)
        try {
            val work = runtime.work
            val id = (work.enqueueOperation(DuskOperationRequest("a", "h", "b")) as Outcome.Value).value
            assertEquals(WorkState.PENDING, work.observe(id).first())
            work.cancel(id)
            work.observe(id).first { it == WorkState.CANCELLED }
            assertTrue(work.pendingOperations.first().isEmpty())
            assertIs<Outcome.Unsupported>(work.enqueueDownload(DuskDownloadRequest("http://127.0.0.1:18891/fixture/file/m6", 262144,
            "2312394bd99545d9de131c24efb781e765ac1aec243f2ed9347597a793a415e9", "\"fixture-v1\"").copy(unmetered = true)))
        } finally { runtime.close() }
    }
    @Test fun ranges() {
        val request = DuskDownloadRequest("http://127.0.0.1:18891/fixture/file/m6", 262144,
            "2312394bd99545d9de131c24efb781e765ac1aec243f2ed9347597a793a415e9", "\"fixture-v1\"")
        checkRange(200, 10, request, null, request.validator)
        checkRange(206, 10, request, "bytes 10-262143/262144", request.validator)
        checkRange(416, 262144, request, "bytes */262144", request.validator)
        assertFails { checkRange(206, 11, request, "bytes 10-262143/262144", request.validator) }
        assertFails { checkRange(416, 2, request, "bytes */262144", request.validator) }
        assertFails { checkRange(200, 0, request, null, "other") }
    }
    @Test fun replayOnce() = runTest {
        val store = MemoryObservableStore()
        val req = DuskOperationRequest("key", "save", "payload", 3)
        val first = DuskWorkRuntime(WorkConfig(store, MutableStateFlow(false)), this)
        val ids = List(8) { async { first.work.enqueueOperation(req) } }.awaitAll().distinct()
        assertEquals(1, ids.size)
        assertIs<Outcome.Failure>(first.work.enqueueOperation(req.copy(payload = "conflict")))
        first.close()
        val online = MutableStateFlow<Boolean?>(false)
        val next = DuskWorkRuntime(WorkConfig(store, online), this)
        var count = 0
        try {
            assertEquals(req, next.work.pendingOperations.first().single().request)
            next.work.registerHandler("save") { count++; it == req }
            online.value = true
            next.work.observe((ids.single() as Outcome.Value).value).first { it == WorkState.SUCCEEDED }
            assertEquals(1, count)
            assertTrue(next.work.pendingOperations.first().isEmpty())
            assertEquals(listOf(1000L, 2000L, 4000L), (1..3).map(::backoff))
            val queue = OperationQueue(store)
            val start = queue.enqueue(req, false, false)
            val retry = checkNotNull(queue.failed(start))
            assertNull(queue.failed(checkNotNull(queue.failed(retry))))
            assertTrue(queue.snapshot().isEmpty())
        } finally { next.close() }
    }
    @Test fun progressBounds() = runTest {
        assertIs<Outcome.Failure>(DuskWorkNotifications().show("task", Progress(5, 4)))
    }
}
