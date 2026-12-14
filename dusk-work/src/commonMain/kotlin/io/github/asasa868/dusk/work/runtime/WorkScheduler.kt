/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 以持久队列为准恢复任务，按网络状态与处理器登记驱动重放。
 */
package io.github.asasa868.dusk.work.runtime

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.work.operation.*
import io.github.asasa868.dusk.work.download.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import io.github.asasa868.dusk.storage.keyvalue.ObservableStore
import io.github.asasa868.dusk.work.DuskWork
import kotlinx.coroutines.sync.*

public typealias WorkId = String
public enum class WorkState { UNKNOWN, PENDING, RUNNING, SUCCEEDED, FAILED, CANCELLED }
public class DuskWorkException(message: String) : IllegalStateException(message)
public class WorkConfig(
    public val store: ObservableStore, public val online: StateFlow<Boolean?>,
    public val host: Any? = null, public val engine: DuskDownloadEngine? = null,
    public val delivered: suspend (WorkId, FileRef) -> Unit = { _, _ -> },
)
internal interface Scheduler {
    val supportsUnmetered: Boolean get() = false
    suspend fun schedule(id: String, strict: Boolean)
    fun cancel(id: String)
    fun close() {}
}
internal expect fun scheduler(host: Any?, run: suspend (String) -> Unit): Scheduler
internal open class LocalScheduler : Scheduler {
    override suspend fun schedule(id: String, strict: Boolean) {}
    override fun cancel(id: String) {}
}
public class DuskWorkRuntime(private val config: WorkConfig, parent: CoroutineScope) : DuskService() {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    private val queue = OperationQueue(config.store)
    private val handlers = MutableStateFlow<Map<String, DuskOperationHandler>>(emptyMap())
    private val states = MutableStateFlow<Map<String, WorkState>>(emptyMap())
    private val gate = Mutex()
    private val scheduling = Mutex()
    private val jobs = mutableMapOf<String, Job>()
    private val platform = scheduler(config.host, ::execute)
    public val work: DuskWork = DuskWork(this)
    internal val pending = queue.entries.map { entries -> entries.filterNot { it.download } }
    init {
        scope.launch {
            combine(queue.entries, config.online, handlers) { entries, online, known ->
                entries.filter { (it.download && config.engine != null || !it.download && it.request.handler in known) &&
                    (online == true || platform !is LocalScheduler) }
            }.collect { entries ->
                for (entry in entries) {
                    if (platform is LocalScheduler) start(entry.id)
                    else if (states.value[entry.id] == null) schedule(entry)
                }
            }
        }
    }
    private fun state(id: String, value: WorkState) { states.update { it + (id to value) } }
    internal fun observe(id: String) = combine(states, queue.entries) { current, entries ->
        current[id] ?: if (entries.any { it.id == id }) WorkState.PENDING else WorkState.UNKNOWN
    }.distinctUntilChanged()
    internal fun register(id: String, handler: DuskOperationHandler) {
        ensureServiceActive()
        require(id.isNotBlank() && scope.isActive)
        handlers.update { it + (id to handler) }
    }
    private suspend fun schedule(entry: DuskPendingOperation) = scheduling.withLock {
        if (states.value[entry.id] != null || queue.snapshot().none { it.id == entry.id }) return@withLock
        platform.schedule(entry.id, entry.unmetered)
        states.update { if (entry.id in it) it else it + (entry.id to WorkState.PENDING) }
    }
    internal suspend fun enqueue(req: DuskOperationRequest, download: Boolean = false, strict: Boolean = false): Outcome<String> {
        ensureServiceActive()
        if (strict && !platform.supportsUnmetered) return Outcome.Unsupported("work.unmetered", "无法判断计费网络")
        if (download && config.engine == null) return Outcome.Unsupported("work.download", "未配置下载引擎")
        return try {
            check(scope.isActive)
            val entry = queue.enqueue(req, download, strict)
            schedule(entry)
            Outcome.Value(entry.id)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Outcome.Failure(DuskFailure("任务入队失败", "enqueue_failed"))
        }
    }
    private suspend fun start(id: String): Job = gate.withLock {
        jobs[id]?.takeIf { it.isActive } ?: scope.launch(start = CoroutineStart.LAZY) {
            while (isActive) {
                val entry = queue.snapshot().firstOrNull { it.id == id } ?: return@launch
                delay((entry.dueMillis - now()).coerceAtLeast(0))
                config.online.first { it == true }
                val handler = if (entry.download) null else handlers.first { entry.request.handler in it }[entry.request.handler]
                state(id, WorkState.RUNNING)
                val success = try {
                    if (entry.download) {
                        val engine = config.engine ?: throw DuskWorkException("未配置下载引擎")
                        val file = DuskDownloadWorker(engine).run(Json.decodeFromString(entry.request.payload))
                        config.delivered(id, file)
                        true
                    } else DuskOperationWorker(checkNotNull(handler)).run(entry.request)
                } catch (error: Exception) { if (error is CancellationException) throw error else false }
                ensureActive()
                if (success) {
                    if (queue.remove(id).isNotEmpty()) state(id, WorkState.SUCCEEDED)
                    return@launch
                }
                if (queue.failed(entry) == null) {
                    ensureActive()
                    state(id, WorkState.FAILED)
                    return@launch
                }
                state(id, WorkState.PENDING)
            }
        }.also { job ->
            jobs[id] = job
            job.invokeOnCompletion { scope.launch { gate.withLock { if (jobs[id] === job) jobs.remove(id) } } }
            job.start()
        }
    }
    private suspend fun execute(id: String) {
        val job = start(id)
        try { job.join() } catch (error: CancellationException) { job.cancel(); throw error }
        if (job.isCancelled && queue.snapshot().any { it.id == id }) throw DuskWorkException("任务中断")
    }
    internal fun cancel(id: String?) {
        ensureServiceActive()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            for (entry in queue.remove(id)) {
                gate.withLock { jobs.remove(entry.id)?.cancel() }
                scheduling.withLock { platform.cancel(entry.id) }
                state(entry.id, WorkState.CANCELLED)
            }
        }
    }
    override suspend fun close() {
        platform.close()
        scope.coroutineContext.job.cancelAndJoin()
    }
}
