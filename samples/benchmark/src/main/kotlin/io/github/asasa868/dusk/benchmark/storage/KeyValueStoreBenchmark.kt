/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 在设备上对照两种持久化实现，用实际内存页大小区分待验与已测环境。
 */
package io.github.asasa868.dusk.benchmark.storage

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tencent.mmkv.MMKV
import io.github.asasa868.dusk.benchmark.BenchmarkEvidence
import io.github.asasa868.dusk.core.KeyValueStore
import io.github.asasa868.dusk.storage.plugin.androidStorage
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Test
import org.junit.runner.RunWith

private class MmkvKeyValueStore(private val delegate: MMKV) : KeyValueStore {
    override suspend fun put(key: String, value: String) {
        require(key.isNotBlank())
        check(delegate.encode(key, value))
        delegate.sync()
    }
    override suspend fun get(key: String): String? = delegate.decodeString(key)
    override suspend fun remove(key: String) { delegate.removeValueForKey(key); delegate.sync() }
    override suspend fun clear() { delegate.clearAll(); delegate.sync() }
    override suspend fun close() { delegate.close() }
}

@RunWith(AndroidJUnit4::class)
class KeyValueStoreBenchmark {
    @Test fun mmkvAndDataStore() = runBlocking {
        val context = BenchmarkEvidence.context
        val environment = BenchmarkEvidence.environment()
        BenchmarkEvidence.write("m9-storage-environment.json", environment)
        BenchmarkEvidence.requirePageSize()
        MMKV.initialize(context)
        val mmkv = StoreBenchmark.measure("MMKV") {
            MmkvKeyValueStore(checkNotNull(MMKV.mmkvWithID("m9_benchmark")))
        }
        val prefs = StoreBenchmark.measure("DataStore", androidStorage(context))
        val report = buildJsonObject {
            environment.forEach { (key, value) -> put(key, value) }
            put("evidenceKind", "storage-samples")
            put("measurementComplete", true)
            put("writeComparisonScope", "mmkv-sync-versus-datastore-transaction-return")
            put("readComparisonScope", "mapped-values-versus-session-snapshot")
            putJsonArray("stores") { add(mmkv); add(prefs) }
        }
        BenchmarkEvidence.write("m9-storage.json", report)
    }
}
