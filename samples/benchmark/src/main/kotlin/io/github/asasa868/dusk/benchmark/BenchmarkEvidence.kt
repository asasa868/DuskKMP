/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 记录安卓基准环境与安装包口径，在严格页大小检查失败前保留真实证据。
 */
package io.github.asasa868.dusk.benchmark

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.system.Os
import android.system.OsConstants
import androidx.test.platform.app.InstrumentationRegistry
import io.github.asasa868.dusk.benchmark.profile.TARGET
import java.io.File
import kotlinx.serialization.json.*

internal object BenchmarkEvidence {
    val context: Context get() = InstrumentationRegistry.getInstrumentation().context
    val pageBytes: Long get() = Os.sysconf(OsConstants._SC_PAGESIZE).also { check(it > 0) }

    fun environment(): JsonObject {
        val pageSize = pageBytes
        val args = InstrumentationRegistry.getArguments()
        val target = context.packageManager.getApplicationInfo(TARGET, 0)
        return buildJsonObject {
            put("schemaVersion", 2)
            put("evidenceKind", "environment-only")
            put("capturedAtEpochMs", System.currentTimeMillis())
            put("targetPackage", TARGET)
            put("packageBytes", packageBytes(target))
            put("benchmarkPackageBytes", packageBytes(context.applicationInfo))
            put("packageSizeScope", "installed-base-and-split-apks")
            put("packageSizeComparison", "not-measured")
            put("targetDebuggable", target.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
            put("pageBytes", pageSize)
            put("page16k", if (pageSize == 16384L) "measured" else "pending")
            put("page16kScope", "runtime-page-size-only")
            put("native16kCompatibility", "not-measured")
            put("require16k", args.getString("require16k") == "true")
            put("fingerprint", Build.FINGERPRINT)
            put("model", Build.MODEL)
            put("sdk", Build.VERSION.SDK_INT)
            put("abi", Build.SUPPORTED_ABIS.firstOrNull().orEmpty())
            putJsonArray("supportedAbis") { Build.SUPPORTED_ABIS.forEach { add(it) } }
            put("benchmarkSuppressErrors", args.getString("androidx.benchmark.suppressErrors").orEmpty())
        }
    }

    fun requirePageSize() {
        if (InstrumentationRegistry.getArguments().getString("require16k") == "true") {
            check(pageBytes == 16384L) { "需要真实的 16 KB 页环境，当前页大小为 $pageBytes 字节" }
        }
    }

    fun write(name: String, report: JsonObject) {
        val requested = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        val directory = requested?.let(::File)
            ?: File(checkNotNull(context.getExternalFilesDir(null)), "benchmark")
        check(directory.isDirectory || directory.mkdirs()) { "无法创建证据目录" }
        val output = File(directory, name)
        output.writeText(report.toString())
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
            putString("duskEvidence", output.absolutePath)
        })
    }

    private fun packageBytes(info: ApplicationInfo): Long =
        (listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()).sumOf { path ->
            File(path).length().also { check(it > 0) { "无法读取安装包大小" } }
        }
}
