package io.github.asasa868.dusk.core.plugin

import io.github.asasa868.dusk.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 区分尚未激活、已跳过、已安装及失败的组件。 */
public enum class PluginInstallState { PENDING, SKIPPED, INSTALLED, FAILED, ROLLED_BACK }
/** 快照只包含稳定标识，禁止记录配置和异常正文。 */
public data class InitializationEntry(
    val key: String, val source: PluginSource, val stage: InitStage = InitStage.STARTUP,
    val process: ProcessPolicy = ProcessPolicy.ALL, val state: PluginInstallState = PluginInstallState.PENDING,
    val errorCode: String? = null,
)
/** 宿主初始化及补偿结果。 */
public data class InitializationReport(
    val phase: DuskPhase, val entries: List<InitializationEntry>, val rollbackFailedKeys: List<String> = emptyList(),
)
/** 延迟批次全成或全退。 */
public data class ActivationReport(val success: Boolean, val installed: List<String>, val errorCode: String? = null)

/** 以宿主为边界串行装配、激活和关闭。 */
public class DuskHost(public val role: ProcessRole) : DuskResource {
    private val gate = Mutex()
    private val report = MutableStateFlow(InitializationReport(DuskPhase.NEW, emptyList()))
    private val runtime = MutableStateFlow<DuskRuntime?>(null)
    private var pending = emptyList<Registration>()
    private var activation: ActivationReport? = null

    /** 首次启动冻结全图，之后复用当前运行时。 */
    public suspend fun initialize(env: DuskEnvironment = DuskEnvironment(), plan: PluginPlan): DuskRuntime = gate.withLock {
        check(report.value.phase in setOf(DuskPhase.NEW, DuskPhase.READY))
        runtime.value?.let { check(it.snapshot().phase == DuskPhase.READY); return@withLock it }
        report.value = report.value.copy(phase = DuskPhase.CONFIGURING)
        try {
            require(role != ProcessRole.UNKNOWN && env.closeTimeoutMillis > 0)
            val graph = plan.freeze(role)
            report.value = InitializationReport(DuskPhase.CREATING, graph.map { it.second })
            val active = graph.filter { it.second.state != PluginInstallState.SKIPPED }
            pending = active.filter { it.second.stage == InitStage.DEFERRED }.map { it.first }
            val start = active.filter { it.second.stage == InitStage.STARTUP }.map { it.first }
            val result = Dusk.assemble(env, start, rolledBack = ::rollback)
            runtime.value = result
            finish(InitStage.STARTUP, null)
            result
        } catch (failure: Throwable) {
            pending = emptyList()
            finish(InitStage.STARTUP, failure)
            throw failure
        }
    }

    /** 所有并发调用共享一次批次结果，取消按协程语义向上传播。 */
    public suspend fun activateDeferred(): ActivationReport = gate.withLock {
        val current = checkNotNull(runtime.value)
        check(current.snapshot().phase == DuskPhase.READY)
        activation?.let { return@withLock it.copy(installed = it.installed.toList()) }
        try {
            if (pending.isNotEmpty()) current.installAdditional(pending, ::rollback)
            finish(InitStage.DEFERRED, null)
            ActivationReport(true, pending.map { it.key.name })
        } catch (failure: Throwable) {
            finish(InitStage.DEFERRED, failure)
            if (failure is CancellationException) {
                activation = ActivationReport(false, emptyList(), "activation_cancelled")
                throw failure
            }
            ActivationReport(false, emptyList(), "activation_failed")
        } finally {
            pending = emptyList()
        }.also { activation = it.copy(installed = it.installed.toList()) }
    }

    private var interruptedKey: String? = null
    private fun rollback(key: String?, keys: List<String>) {
        interruptedKey = key
        report.value = report.value.copy(rollbackFailedKeys = keys)
    }

    private fun finish(stage: InitStage, failure: Throwable?) {
        val failedKey = (failure as? DuskInitializationException)?.pluginName ?: interruptedKey
        val phase = if (stage == InitStage.STARTUP && failure != null) DuskPhase.FAILED else DuskPhase.READY
        var reached = false
        report.value = report.value.copy(phase = phase, entries = report.value.entries.map { entry ->
            when {
                entry.stage != stage || entry.state == PluginInstallState.SKIPPED || reached -> entry
                failure == null -> entry.copy(state = PluginInstallState.INSTALLED)
                entry.key == failedKey || failedKey == null -> {
                    reached = failedKey != null
                    entry.copy(state = PluginInstallState.FAILED, errorCode = if (failure is CancellationException) "cancelled" else "installation_failed")
                }
                else -> entry.copy(state = PluginInstallState.ROLLED_BACK)
            }
        })
    }

    /** 获取当前实例已发布的服务。 */
    public fun <S : DuskResource> service(key: ServiceKey<S>): S = checkNotNull(runtime.value).service(key)

    /** 返回可独立读取的脱敏副本。 */
    public fun initializationSnapshot(): InitializationReport = report.value.let {
        it.copy(phase = runtime.value?.snapshot()?.phase ?: it.phase, entries = it.entries.toList(), rollbackFailedKeys = it.rollbackFailedKeys.toList())
    }

    override suspend fun close(): Unit = withContext(NonCancellable) {
        gate.withLock {
            pending = emptyList()
            report.value = report.value.copy(phase = DuskPhase.CLOSED)
            runtime.value
        }?.close()
        Unit
    }
}
