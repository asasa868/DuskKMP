/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 各端使用同一组键值，按操作记录耗时并在重开后逐项校验。
 */
package io.github.asasa868.dusk.benchmark.storage

import io.github.asasa868.dusk.core.KeyValueStore
import io.github.asasa868.dusk.storage.plugin.StorageLocation
import io.github.asasa868.dusk.storage.plugin.StorageRuntime
import kotlin.time.TimeSource
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

internal data class BenchmarkReport(val writeNs: List<Long>, val readNs: List<Long>) {
    init {
        require(writeNs.isNotEmpty() && writeNs.size == readNs.size)
        require(writeNs.all { it >= 0 } && readNs.all { it >= 0 })
    }

    fun json(engine: String): JsonObject = buildJsonObject {
        require(engine.isNotBlank())
        put("schemaVersion", 2)
        put("engine", engine)
        put("dataset", "m9-v1")
        put("count", writeNs.size)
        put("clock", "monotonic")
        put("writeBoundary", "put-return")
        put("readBoundary", "get-return-in-current-session")
        put("readSource", if (engine == "MMKV") "memory-mapped-value" else "session-snapshot")
        put("persistenceScope", "same-process-reopen")
        put("crashRecovery", "not-measured")
        put("warmupCount", 0)
        putJsonArray("writeNs") { writeNs.forEach { add(it) } }
        putJsonArray("readNs") { readNs.forEach { add(it) } }
    }
}

internal object StoreBenchmark {
    const val COUNT = 100
    private fun key(index: Int) = "m9-$index"
    private fun value(index: Int) = "暮光阅读-$index-" + "a".repeat(128)

    /** 写入计至接口返回，读取计量当前会话快照，持久性另行校验。 */
    suspend fun run(store: KeyValueStore, count: Int): BenchmarkReport {
        require(count > 0)
        val rows = List(count) { key(it) to value(it) }
        val writes = rows.map { (key, value) ->
            val start = TimeSource.Monotonic.markNow()
            store.put(key, value)
            start.elapsedNow().inWholeNanoseconds
        }
        val reads = rows.map { (key, value) ->
            val start = TimeSource.Monotonic.markNow()
            val actual = store.get(key)
            val elapsed = start.elapsedNow().inWholeNanoseconds
            check(actual == value) { "读回不一致 $key" }
            elapsed
        }
        return BenchmarkReport(writes, reads)
    }

    /** 只对基准专用仓执行清空，重开后不复用原会话快照。 */
    suspend fun measure(engine: String, open: suspend () -> KeyValueStore): JsonObject {
        require(engine.isNotBlank())
        val openStart = TimeSource.Monotonic.markNow()
        val writer = open()
        val openNs = openStart.elapsedNow().inWholeNanoseconds
        val report = try {
            writer.clear()
            run(writer, COUNT)
        } finally { withContext(NonCancellable) { writer.close() } }
        val reopenStart = TimeSource.Monotonic.markNow()
        val reader = open()
        val reopenNs = reopenStart.elapsedNow().inWholeNanoseconds
        try {
            repeat(COUNT) { check(reader.get(key(it)) == value(it)) { "重开后数据丢失 $it" } }
            reader.remove(key(0))
            check(reader.get(key(0)) == null) { "删除后仍能读到键值" }
            reader.clear()
        } finally { withContext(NonCancellable) { reader.close() } }
        val verifier = open()
        try {
            repeat(COUNT) { check(verifier.get(key(it)) == null) { "清空后重开仍有数据 $it" } }
        } finally { withContext(NonCancellable) { verifier.close() } }
        return buildJsonObject {
            report.json(engine).forEach { (key, value) -> put(key, value) }
            put("valueEncoding", "UTF-8")
            put("valueBytesMin", value(0).encodeToByteArray().size)
            put("valueBytesMax", value(COUNT - 1).encodeToByteArray().size)
            put("openNs", openNs)
            put("reopenNs", reopenNs)
            put("reopened", true)
            put("verifiedCount", COUNT)
            put("removeVerified", true)
            put("clearReopened", true)
        }
    }

    suspend fun measure(engine: String, location: StorageLocation): JsonObject {
        val runtime = StorageRuntime(location)
        return try { measure(engine) { runtime.store("m9_benchmark") } }
        finally { withContext(NonCancellable) { runtime.close() } }
    }
}
