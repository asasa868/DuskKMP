/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:04"
 * @version 0.1.0-alpha01
 * @description 逐例隔离测试基座，管理容器、替身、虚拟调度器与无残留关闭断言。
 */
package io.github.asasa868.dusk.testing.harness

import io.github.asasa868.dusk.compose.overlay.Feedback
import io.github.asasa868.dusk.compose.overlay.OverlayController
import io.github.asasa868.dusk.core.DuskEnvironment
import io.github.asasa868.dusk.core.DuskPhase
import io.github.asasa868.dusk.core.DuskResource
import io.github.asasa868.dusk.core.DuskRuntime
import io.github.asasa868.dusk.core.di.DuskDI
import io.github.asasa868.dusk.core.plugin.DuskHost
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.ProcessRole
import io.github.asasa868.dusk.storage.plugin.StorageLocation
import io.github.asasa868.dusk.storage.plugin.memoryStorage
import io.github.asasa868.dusk.storage.room.DatabaseRegistry
import io.github.asasa868.dusk.testing.fakes.FakeDuskClock
import io.github.asasa868.dusk.testing.fakes.FakeKeyValueStore
import io.github.asasa868.dusk.testing.fakes.FakeNetworkMonitor
import io.github.asasa868.dusk.testing.fakes.FakePermissionRequester
import io.github.asasa868.dusk.webview.core.DuskWebViewRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 网页内核为进程资源，首个进入与最后退出的清理必须和计数变化同步。 */
private object HarnessRegistry {
    private val gate = Mutex()
    private var active = 0

    suspend fun acquire() = gate.withLock {
        if (active == 0) DuskWebViewRuntime.reset()
        active += 1
    }

    suspend fun resetIfAlone() = gate.withLock {
        if (active == 1) DuskWebViewRuntime.reset()
    }

    suspend fun release() = gate.withLock {
        check(active > 0)
        active -= 1
        if (active == 0) DuskWebViewRuntime.reset()
    }
}

/** 每轮重建全部可变状态，旧引用和旧调度器都不能影响下一轮。 */
@OptIn(ExperimentalCoroutinesApi::class)
private class HarnessState(timeoutMillis: Long) {
    val scheduler = TestCoroutineScheduler()
    val dispatcher = UnconfinedTestDispatcher(scheduler)
    val clock = FakeDuskClock()
    val networkMonitor = FakeNetworkMonitor()
    val permissions = FakePermissionRequester()
    val keyValueStore = FakeKeyValueStore()
    val di = DuskDI()
    val environment = DuskEnvironment(
        clock = clock,
        timeSource = scheduler.timeSource,
        dispatchers = io.github.asasa868.dusk.core.DuskDispatchers(dispatcher),
        closeTimeoutMillis = timeoutMillis,
    )
    val feedback = Feedback()
    val overlay = OverlayController(feedback)
    val storage = memoryStorage()
    val databases = DatabaseRegistry()
    val job = SupervisorJob()
    val scope = CoroutineScope(job + dispatcher)
    val host = DuskHost(ProcessRole.MAIN)
    var runtime: DuskRuntime? = null
    var disposed = false
}

/** 每个基座独立装配，重置和关闭串行执行。 */
@OptIn(ExperimentalCoroutinesApi::class)
public class DuskTestHarness internal constructor(
    private val template: PluginPlan,
    private val closeTimeoutMillis: Long,
) : DuskResource {
    private val gate = Mutex()
    private var state = HarnessState(closeTimeoutMillis)
    private var closed = false

    /** 本轮虚拟时间调度器，与运行时单调时钟同步。 */
    public val scheduler: TestCoroutineScheduler get() = state.scheduler
    public val dispatcher: TestDispatcher get() = state.dispatcher
    public val clock: FakeDuskClock get() = state.clock
    public val networkMonitor: FakeNetworkMonitor get() = state.networkMonitor
    public val permissions: FakePermissionRequester get() = state.permissions
    public val keyValueStore: FakeKeyValueStore get() = state.keyValueStore
    public val di: DuskDI get() = state.di
    public val environment: DuskEnvironment get() = state.environment
    public val feedback: Feedback get() = state.feedback
    public val overlay: OverlayController get() = state.overlay
    public val storage: StorageLocation get() = state.storage
    public val databases: DatabaseRegistry get() = state.databases
    public val scope: CoroutineScope get() = state.scope
    public val host: DuskHost get() {
        check(state.runtime != null) { "测试基座未启动或已关闭" }
        return state.host
    }
    public val runtime: DuskRuntime get() = checkNotNull(state.runtime) { "测试基座未启动或已关闭" }

    /** 重建失败时彻底关闭基座并释放网页登记，避免半初始化状态。 */
    public suspend fun reset() {
        gate.withLock {
            check(!closed) { "测试基座已关闭" }
            try {
                disposeState()
                HarnessRegistry.resetIfAlone()
                state = HarnessState(closeTimeoutMillis)
                startRuntime()
            } catch (failure: Throwable) {
                finish(failure)
                throw failure
            }
        }
    }

    /** 关闭后保留已取消的作用域，重复调用不再创建或释放任何资源。 */
    override suspend fun close() {
        withContext(NonCancellable) {
            gate.withLock { if (!closed) finish() }
        }
    }

    private suspend fun finish(original: Throwable? = null) = withContext(NonCancellable) {
        closed = true
        try {
            if (!state.disposed) disposeState()
        } catch (failure: Throwable) {
            if (original == null) throw failure
            original.addSuppressed(failure)
        } finally {
            HarnessRegistry.release()
        }
    }

    /** 即使插件关闭失败也继续清理，保留首个错误并附带其余失败。 */
    private suspend fun disposeState() = withContext(NonCancellable) {
        state.disposed = true
        val previous = state.runtime
        state.runtime = null
        val failures = mutableListOf<Throwable>()
        state.job.cancel()
        permissions.close()
        runCatching {
            coroutineScope {
                val closing = async(start = CoroutineStart.UNDISPATCHED) { runCatching { state.host.close() } }
                // 运行时使用独立虚拟时间，关闭中的延迟与超时需由本轮调度器驱动。
                // 每个组件独享一份关闭预算，最后再等待运行时作用域退出。
                val budgets = (previous?.snapshot()?.installedPlugins?.size ?: 0) + 1
                for (step in 1..budgets) {
                    if (closing.isCompleted && state.job.isCompleted) break
                    scheduler.advanceTimeBy(closeTimeoutMillis)
                    scheduler.runCurrent()
                }
                closing.await().getOrThrow()
            }
        }.exceptionOrNull()?.let { failures += it }
        if (previous != null) {
            if (previous.snapshot().phase != DuskPhase.CLOSED) failures += AssertionError("运行时未关闭")
            previous.scope.coroutineContext[Job]?.let { checkCompleted(it, "运行时", failures) }
        }
        runCatching {
            withTimeoutOrNull(closeTimeoutMillis) { state.job.cancelAndJoin() }
        }.exceptionOrNull()?.let { failures += it }
        checkCompleted(state.job, "测试基座", failures)
        keyValueStore.close()
        clock.reset()
        networkMonitor.reset()
        di.clearAll()
        overlay.dismissLoading()
        feedback.toastEnabled = false
        runCatching { databases.close() }.exceptionOrNull()?.let { failures += it }
        if (failures.isNotEmpty()) {
            val first = failures.first()
            failures.drop(1).forEach { first.addSuppressed(it) }
            throw first
        }
    }

    private fun checkCompleted(job: Job, owner: String, failures: MutableList<Throwable>) {
        val pending = job.children.count { !it.isCompleted }
        if (!job.isCompleted || pending != 0) failures += AssertionError("$owner 关闭超时，仍有 $pending 个未结束的子任务")
    }

    private suspend fun startRuntime() {
        state.runtime = withContext(io.github.asasa868.dusk.webview.core.IsolatedWebPolicy()) {
            state.host.initialize(environment, template.fork())
        }
    }

    public companion object {
        /** 创建独立基座，原计划仍可继续使用。 */
        public suspend fun create(plan: PluginPlan): DuskTestHarness {
            val template = plan.fork()
            HarnessRegistry.acquire()
            val harness = DuskTestHarness(template, closeTimeoutMillis = 5_000L)
            try {
                harness.startRuntime()
                return harness
            } catch (failure: Throwable) {
                harness.finish(failure)
                throw failure
            }
        }
    }
}
