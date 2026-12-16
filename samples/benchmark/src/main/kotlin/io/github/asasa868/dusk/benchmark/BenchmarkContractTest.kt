/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 验证采样输入、重开持久性、清空持久性及失败后的资源释放。
 */
package io.github.asasa868.dusk.benchmark

import io.github.asasa868.dusk.benchmark.profile.StartupScenario
import io.github.asasa868.dusk.benchmark.storage.BenchmarkReport
import io.github.asasa868.dusk.benchmark.storage.StoreBenchmark
import io.github.asasa868.dusk.core.KeyValueStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

/** 与设备基准同批执行，内存替身只验证采集契约，不作为性能数据。 */
class BenchmarkContractTest {
    @Test fun startupPreservesRawObservation() {
        assertEquals(123.5, StartupScenario { 123.5 }.measureColdStart().elapsedMs, 0.0)
    }

    @Test fun startupRejectsInvalidClockValues() {
        listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY).forEach { value ->
            expectFailure<IllegalArgumentException> { StartupScenario { value }.measureColdStart() }
        }
    }

    @Test fun samplesRejectEmptyMismatchedAndNegativeDurations() {
        expectFailure<IllegalArgumentException> { BenchmarkReport(emptyList(), emptyList()) }
        expectFailure<IllegalArgumentException> { BenchmarkReport(listOf(1), listOf(1, 2)) }
        expectFailure<IllegalArgumentException> { BenchmarkReport(listOf(-1), listOf(1)) }
        expectFailure<IllegalArgumentException> { BenchmarkReport(listOf(1), listOf(-1)) }
        assertEquals(1, BenchmarkReport(listOf(0), listOf(0)).writeNs.size)
    }

    @Test fun storageVerifiesReopenAndPersistentClear() = runBlocking {
        val disk = mutableMapOf<String, String>()
        val sessions = mutableListOf<Session>()

        val result = StoreBenchmark.measure("fixture") { Session(disk).also { sessions.add(it) } }

        assertEquals("true", result.getValue("reopened").jsonPrimitive.content)
        assertEquals("true", result.getValue("clearReopened").jsonPrimitive.content)
        assertEquals("100", result.getValue("verifiedCount").jsonPrimitive.content)
        assertEquals("same-process-reopen", result.getValue("persistenceScope").jsonPrimitive.content)
        assertEquals(3, sessions.size)
        assertTrue(sessions.all { it.closed })
        assertTrue(disk.isEmpty())
    }

    @Test fun storageRejectsLostWritesAfterReopen() = runBlocking {
        val sessions = mutableListOf<Session>()

        expectSuspendFailure<IllegalStateException> {
            StoreBenchmark.measure("fixture") { Session(mutableMapOf()).also { sessions.add(it) } }
        }

        assertEquals(2, sessions.size)
        assertTrue(sessions.all { it.closed })
    }

    @Test fun storageRejectsClearThatDoesNotPersist() = runBlocking {
        val disk = mutableMapOf<String, String>()
        val sessions = mutableListOf<Session>()

        expectSuspendFailure<IllegalStateException> {
            StoreBenchmark.measure("fixture") { Session(disk, persistClear = false).also { sessions.add(it) } }
        }

        assertEquals(3, sessions.size)
        assertTrue(sessions.all { it.closed })
    }

    @Test fun storageClosesWriterAfterReadMismatch() = runBlocking {
        val session = Session(mutableMapOf(), corruptRead = true)

        expectSuspendFailure<IllegalStateException> { StoreBenchmark.measure("fixture") { session } }

        assertTrue(session.closed)
    }

    @Test fun storageRejectsEmptyDatasetAndEngine() = runBlocking {
        val session = Session(mutableMapOf())

        expectSuspendFailure<IllegalArgumentException> { StoreBenchmark.run(session, 0) }
        expectSuspendFailure<IllegalArgumentException> { StoreBenchmark.measure(" ") { error("不应打开存储") } }

        assertTrue(session.data.isEmpty())
    }
}

private class Session(
    private val disk: MutableMap<String, String>,
    private val persistClear: Boolean = true,
    private val corruptRead: Boolean = false,
) : KeyValueStore {
    val data = disk.toMutableMap()
    var closed = false

    override suspend fun put(key: String, value: String) { data[key] = value; disk[key] = value }
    override suspend fun get(key: String): String? = if (corruptRead) null else data[key]
    override suspend fun remove(key: String) { data.remove(key); disk.remove(key) }
    override suspend fun clear() { data.clear(); if (persistClear) disk.clear() }
    override suspend fun close() { closed = true }
}

private inline fun <reified T : Throwable> expectFailure(block: () -> Unit) {
    try { block() } catch (error: Throwable) {
        if (error is T) return
        throw error
    }
    throw AssertionError("预期异常未发生：${T::class.simpleName}")
}

private suspend inline fun <reified T : Throwable> expectSuspendFailure(block: suspend () -> Unit) {
    try { block() } catch (error: Throwable) {
        if (error is T) return
        throw error
    }
    throw AssertionError("预期异常未发生：${T::class.simpleName}")
}
