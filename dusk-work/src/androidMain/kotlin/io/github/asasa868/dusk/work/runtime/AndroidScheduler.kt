/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 延迟获取宿主管理器并使用唯一任务，未恢复宿主时请求重试。
 */
package io.github.asasa868.dusk.work.runtime

import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.work.*
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap

private val registry = ConcurrentHashMap<String, suspend (String) -> Unit>()
public class DuskAndroidWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val key = inputData.getString("key") ?: return Result.failure()
        val run = registry[key] ?: return Result.retry()
        return try { run(key); registry.remove(key, run); Result.success() } catch (error: DuskWorkException) { Result.retry() }
    }
}
internal actual fun scheduler(host: Any?, run: suspend (String) -> Unit): Scheduler {
    val context = (host as? Context)?.applicationContext ?: return LocalScheduler()
    return object : Scheduler {
        private val manager by lazy {
            synchronized(WorkManager::class.java) {
                if (!WorkManager.isInitialized() && context !is Configuration.Provider) {
                    WorkManager.initialize(context, Configuration.Builder().build())
                }
                WorkManager.getInstance(context)
            }
        }
        override val supportsUnmetered = true
        override suspend fun schedule(id: String, strict: Boolean) {
            // 进程恢复时重建调度记录，避免沿用已停止进程的等待状态。
            val policy = if (registry.put(id, run) == null) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            // 局域服务可在公网验证失败时访问，计费限制仍由系统强制执行。
            val constraints = Constraints.Builder().apply {
                if (strict) setRequiredNetworkType(NetworkType.UNMETERED)
                else setRequiredNetworkRequest(NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), NetworkType.CONNECTED)
            }.build()
            val request = OneTimeWorkRequestBuilder<DuskAndroidWorker>().setConstraints(constraints)
                .setInputData(workDataOf("key" to id)).build()
            withContext(Dispatchers.IO) { manager.enqueueUniqueWork("dusk.$id", policy, request).result.get() }
        }
        override fun cancel(id: String) { registry.remove(id); manager.cancelUniqueWork("dusk.$id") }
        override fun close() { registry.entries.removeIf { it.value === run } }
    }
}
