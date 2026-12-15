/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 在设备上对照两种持久化实现，用实际内存页大小区分待验与已测环境。
 */
package io.github.asasa868.dusk.benchmark.storage

import android.os.Build
import android.system.Os
import android.system.OsConstants
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tencent.mmkv.MMKV
import io.github.asasa868.dusk.benchmark.profile.TARGET
import io.github.asasa868.dusk.core.KeyValueStore
import io.github.asasa868.dusk.storage.plugin.androidStorage
import java.io.File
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
    override suspend fun remove(key: String) { delegate.removeValueForKey(key) }
    override suspend fun clear() { delegate.clearAll() }
    override suspend fun close() { delegate.close() }
}

@RunWith(AndroidJUnit4::class)
class KeyValueStoreBenchmark {
    @Test fun mmkvAndDataStore() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val context = InstrumentationRegistry.getInstrumentation().context
        val pageBytes = Os.sysconf(OsConstants._SC_PAGESIZE)
        check(pageBytes > 0)
        if (args.getString("require16k") == "true") {
            check(pageBytes == 16384L) { "需要真实的 16 KB 页环境，当前页大小为 $pageBytes 字节" }
        }
        MMKV.initialize(context)
        val mmkv = StoreBenchmark.measure("MMKV") {
            MmkvKeyValueStore(checkNotNull(MMKV.mmkvWithID("m9_benchmark")))
        }
        val prefs = StoreBenchmark.measure("DataStore", androidStorage(context))
        val target = context.packageManager.getApplicationInfo(TARGET, 0)
        val bytes = (listOf(target.sourceDir) + target.splitSourceDirs.orEmpty()).sumOf { File(it).length() }
        check(bytes > 0)
        val report = buildJsonObject {
            put("packageBytes", bytes)
            put("pageBytes", pageBytes)
            put("page16k", if (pageBytes == 16384L) "measured" else "pending")
            put("fingerprint", Build.FINGERPRINT)
            put("model", Build.MODEL)
            put("sdk", Build.VERSION.SDK_INT)
            put("abi", Build.SUPPORTED_ABIS.first())
            putJsonArray("stores") { add(mmkv); add(prefs) }
        }
        val output = File(checkNotNull(args.getString("additionalTestOutputDir")))
        check(output.isDirectory || output.mkdirs())
        File(output, "m9-storage.json").writeText(report.toString())
    }
}
