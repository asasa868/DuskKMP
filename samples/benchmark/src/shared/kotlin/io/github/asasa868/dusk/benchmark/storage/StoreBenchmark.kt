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
import kotlinx.serialization.json.*

internal data class BenchmarkReport(val writeNs: List<Long>, val readNs: List<Long>) {
    fun json(engine: String): JsonObject = buildJsonObject {
        put("engine", engine)
        put("dataset", "m9-v1")
        put("count", writeNs.size)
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
        val writer = open()
        val report = try {
            writer.clear()
            run(writer, COUNT)
        } finally { writer.close() }
        val reader = open()
        try {
            repeat(COUNT) { check(reader.get(key(it)) == value(it)) { "重开后数据丢失 $it" } }
            reader.clear()
        } finally { reader.close() }
        return JsonObject(report.json(engine) + ("reopened" to JsonPrimitive(true)))
    }

    suspend fun measure(engine: String, location: StorageLocation): JsonObject {
        val runtime = StorageRuntime(location)
        return try { measure(engine) { runtime.store("m9_benchmark") } } finally { runtime.close() }
    }
}
