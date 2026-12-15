/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:02"
 * @version 0.1.0-alpha01
 * @description 收集组件配置，校验依赖图并管理运行时资源。
 */
package io.github.asasa868.dusk.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

internal class Registration(
    val key: ServiceKey<*>,
    val dependencies: Set<ServiceKey<*>>,
    val copyInto: (DuskBuilder) -> Unit,
    val validate: () -> Unit,
    val create: suspend (DuskContext) -> ResourceBinding<*>,
)

/** 一次创建专用的配置收集器；冻结后或发生配置错误后不能再次使用。 */
public class DuskBuilder internal constructor() {
    private val registrations = linkedMapOf<ServiceKey<*>, Registration>()
    private val names = mutableSetOf<String>()
    private var sealed = false
    private var invalid = false
    internal var failurePluginName: String? = null
        private set

    /** 收集组件并冻结配置；重复标识会使本构建器永久失效。 */
    public fun <Configuration : Any, Service : DuskService> install(
        plugin: DuskPlugin<Configuration, Service>,
        configuration: Configuration,
    ) {
        check(!sealed && !invalid) { "配置收集器已冻结或失效" }
        try {
            require(names.add(plugin.key.name)) { "组件标识重复：" + plugin.key.name }
            val frozen = plugin.freeze(configuration)
            registrations[plugin.key] = Registration(
                plugin.key,
                plugin.dependencies.toSet(),
                { target -> target.install(plugin, frozen) },
                { plugin.validate(frozen) },
                { plugin.create(it, frozen) },
            )
        } catch (failure: Throwable) {
            invalid = true
            failurePluginName = plugin.key.name
            throw failure
        }
    }

    /** 仅覆盖已安装的同一个类型化键；替换失败会使整个配置失效。 */
    public fun <Configuration : Any, Service : DuskService> replace(
        plugin: DuskPlugin<Configuration, Service>,
        configuration: Configuration,
    ) {
        check(!sealed && !invalid) { "配置收集器已冻结或失效" }
        if (plugin.key !in registrations) {
            invalid = true
            failurePluginName = plugin.key.name
            error("只能替换已安装的同一个服务键")
        }
        registrations.remove(plugin.key)
        names.remove(plugin.key.name)
        install(plugin, configuration)
    }

    /** 禁装已登记服务；未安装时幂等，残留依赖由最终校验明确拒绝。 */
    public fun disable(key: ServiceKey<*>) {
        check(!sealed && !invalid) { "配置收集器已冻结或失效" }
        if (registrations.remove(key) != null) names.remove(key.name)
    }

    /** 从登记快照重新冻结配置，禁止复制失败的配置或覆盖已使用的收集器。 */
    internal fun copyInto(target: DuskBuilder) {
        check(!invalid && failurePluginName == null) { "配置收集器已失效" }
        check(target.registrations.isEmpty() && !target.sealed && !target.invalid)
        registrations.values.forEach { it.copyInto(target) }
    }

    internal fun freeze(): List<Registration> {
        check(!sealed && !invalid) { "配置收集器已冻结或失效" }
        sealed = true
        registrations.values.forEach { registration ->
            try { registration.validate() }
            catch (failure: Throwable) {
                failurePluginName = registration.key.name
                throw failure
            }
        }
        val visiting = mutableSetOf<ServiceKey<*>>()
        val visited = mutableSetOf<ServiceKey<*>>()
        val result = mutableListOf<Registration>()
        fun visit(key: ServiceKey<*>) {
            if (key in visited) return
            require(visiting.add(key)) { "组件依赖存在环：" + key.name }
            val registration = registrations[key] ?: error("缺少组件依赖：" + key.name)
            registration.dependencies.forEach(::visit)
            visiting.remove(key)
            visited.add(key)
            result += registration
        }
        registrations.keys.forEach { key ->
            try { visit(key) }
            catch (failure: Throwable) {
                failurePluginName = key.name
                throw failure
            }
        }
        return result.toList()
    }
}

internal data class Installed(val key: String, val binding: ResourceBinding<*>)
internal data class CloseFailure(val key: String, val cause: Throwable)

internal suspend fun release(installed: List<Installed>, timeout: Long): List<CloseFailure> {
    val failures = mutableListOf<CloseFailure>()
    for (entry in installed.asReversed()) {
        if (entry.binding.ownership == ResourceOwnership.BORROWED) continue
        try {
            withTimeout(timeout) { entry.binding.service.close() }
        } catch (failure: Throwable) {
            failures += CloseFailure(entry.key, failure)
        }
    }
    return failures
}

internal suspend fun shutdown(job: Job, installed: List<Installed>, timeout: Long): List<CloseFailure> {
    val failures = mutableListOf<CloseFailure>()
    try { job.cancel() } catch (failure: Throwable) { failures += CloseFailure("core.scope", failure) }
    failures += release(installed, timeout)
    try { withTimeout(timeout) { job.join() } } catch (failure: Throwable) {
        failures += CloseFailure("core.scope", failure)
    }
    return failures
}

private class ClosingContext(val runtime: DuskRuntime) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ClosingContext>
}

/** 独立框架实例；并发关闭共享同一次释放过程，不维护全局默认实例。 */
public class DuskRuntime internal constructor(
    public val environment: DuskEnvironment,
    public val scope: CoroutineScope,
    private val job: Job,
    installed: List<Installed>,
    private val services: Map<ServiceKey<*>, DuskResource>,
    private val lifecycle: DuskLifecycle,
) : DuskResource {
    private val closeGate = Mutex()
    private val installed = installed.toMutableList()
    private val deferred = MutableStateFlow<Map<ServiceKey<*>, DuskResource>>(emptyMap())
    private val completedClose = CompletableDeferred<List<CloseFailure>>()
    private val state = MutableStateFlow(DuskSnapshot(DuskPhase.READY, installed.map { it.key }, emptyList()))

    /** 获取已安装服务；关闭开始后立即拒绝新的查找。 */
    public fun <Service : DuskResource> service(key: ServiceKey<Service>): Service {
        if (lifecycle.phase != DuskPhase.READY) throw DuskLifecycleException(lifecycle.phase)
        @Suppress("UNCHECKED_CAST")
        return (services[key] ?: deferred.value[key] ?: error("未安装组件：" + key.name)) as Service
    }

    /** 冻结校验后的延迟阶段插件安装到同一运行时，失败时仅回滚当前批次。 */
    internal suspend fun installAdditional(registrations: List<Registration>, rolledBack: (String?, List<String>) -> Unit) {
        closeGate.withLock {
            lifecycle.ensureActive()
            val batch = SupervisorJob(job)
            val batchScope = CoroutineScope(scope.coroutineContext + batch)
            val pending = mutableListOf<Installed>()
            val registry = linkedMapOf<ServiceKey<*>, DuskResource>()
            var installing: String? = null
            try {
                for (registration in registrations) {
                    currentCoroutineContext().ensureActive()
                    installing = registration.key.name
                    val context = DuskContext(environment, batchScope, lifecycle, services + registry, registration.dependencies)
                    val binding = registration.create(context)
                    pending += Installed(registration.key.name, binding)
                    (binding.service as DuskService).bind(lifecycle)
                    registry[registration.key] = binding.service
                }
                currentCoroutineContext().ensureActive()
                installed += pending
                deferred.value = registry.toMap()
                state.value = state.value.copy(installedPlugins = installed.map { it.key })
            } catch (failure: Throwable) {
                val rollback = withContext(NonCancellable) { shutdown(batch, pending, environment.closeTimeoutMillis) }
                rolledBack(installing, rollback.map { it.key })
                if (failure is CancellationException) {
                    rollback.forEach { failure.addSuppressed(it.cause) }
                    throw failure
                }
                throw DuskInitializationException(InitializationStage.INSTALLATION, installing, rollback.map { it.key }, failure)
            }
        }
    }

    /** 返回独立的脱敏快照；调用方修改其列表也不会影响内部状态。 */
    public fun snapshot(): DuskSnapshot = state.value.let {
        it.copy(installedPlugins = it.installedPlugins.toList(), failedClosures = it.failedClosures.toList())
    }

    /**
     * 停止自建作用域并逆序关闭拥有的资源；并发与重复调用复用同一结果。
     * 关闭过程不受调用方取消中断；超时或补偿失败仍释放其余组件并报告失败。
     */
    override suspend fun close() {
        if (currentCoroutineContext()[ClosingContext]?.runtime === this) {
            throw DuskLifecycleException(DuskPhase.CLOSING)
        }
        closeGate.withLock {
            if (lifecycle.phase == DuskPhase.READY) {
                lifecycle.transition(DuskPhase.CLOSING)
                state.value = state.value.copy(phase = DuskPhase.CLOSING)
                // 独立关闭作用域确保等待者取消不会取消资源释放。
                val closingJob = SupervisorJob()
                CoroutineScope(environment.dispatchers.worker + closingJob + ClosingContext(this))
                    .launch(start = CoroutineStart.UNDISPATCHED) {
                        val failures = mutableListOf<CloseFailure>()
                        try {
                            failures += shutdown(job, installed, environment.closeTimeoutMillis)
                        } catch (failure: Throwable) {
                            failures += CloseFailure("core.close", failure)
                        } finally {
                            lifecycle.transition(DuskPhase.CLOSED)
                            state.value = state.value.copy(phase = DuskPhase.CLOSED, failedClosures = failures.map { it.key })
                            completedClose.complete(failures.toList())
                            closingJob.complete()
                        }
                    }
            }
        }
        val failures = completedClose.await()
        if (failures.isNotEmpty()) {
            throw DuskCloseException(failures.map { it.key }).also { result ->
                failures.forEach { result.addSuppressed(it.cause) }
            }
        }
    }
}

/** 框架创建门面；只在配置全部验证成功后创建作用域和组件资源。 */
public object Dusk {
    /** 显式创建一个实例；失败会逆序回滚自建资源，取消保持协程取消语义。 */
    public suspend fun create(
        environment: DuskEnvironment = DuskEnvironment(),
        configure: DuskBuilder.() -> Unit = {},
    ): DuskRuntime {
        currentCoroutineContext().ensureActive()
        val lifecycle = DuskLifecycle()
        lifecycle.transition(DuskPhase.CONFIGURING)
        val builder = DuskBuilder()
        val registrations = try {
            require(environment.closeTimeoutMillis > 0) { "关闭等待预算必须大于零" }
            builder.apply(configure).freeze()
        } catch (cancellation: CancellationException) {
            lifecycle.transition(DuskPhase.FAILED)
            throw cancellation
        } catch (failure: Throwable) {
            lifecycle.transition(DuskPhase.FAILED)
            throw DuskInitializationException(InitializationStage.CONFIGURATION, builder.failurePluginName, emptyList(), failure)
        }
        return assemble(environment, registrations, lifecycle)
    }

    internal suspend fun assemble(
        environment: DuskEnvironment,
        registrations: List<Registration>,
        lifecycle: DuskLifecycle = DuskLifecycle(),
        rolledBack: (String?, List<String>) -> Unit = { _, _ -> },
    ): DuskRuntime {
        currentCoroutineContext().ensureActive()
        lifecycle.transition(DuskPhase.CREATING)
        val job = SupervisorJob()
        val scope = CoroutineScope(environment.dispatchers.worker + job)
        val installed = mutableListOf<Installed>()
        val services = linkedMapOf<ServiceKey<*>, DuskResource>()
        var installing: String? = null
        try {
            for (registration in registrations) {
                currentCoroutineContext().ensureActive()
                installing = registration.key.name
                val context = DuskContext(environment, scope, lifecycle, services.toMap(), registration.dependencies)
                val binding = registration.create(context)
                installed += Installed(registration.key.name, binding)
                (binding.service as DuskService).bind(lifecycle)
                services[registration.key] = binding.service
                currentCoroutineContext().ensureActive()
            }
            currentCoroutineContext().ensureActive()
            lifecycle.transition(DuskPhase.READY)
            return DuskRuntime(environment, scope, job, installed.toList(), services.toMap(), lifecycle)
        } catch (failure: Throwable) {
            lifecycle.transition(DuskPhase.FAILED)
            val rollback = withContext(NonCancellable) {
                shutdown(job, installed, environment.closeTimeoutMillis)
            }
            rolledBack(installing, rollback.map { it.key })
            if (failure is CancellationException) {
                rollback.forEach { failure.addSuppressed(it.cause) }
                throw failure
            }
            throw DuskInitializationException(
                InitializationStage.INSTALLATION, installing, rollback.map { it.key }, failure,
            ).also { result -> rollback.forEach { result.addSuppressed(it.cause) } }
        }
    }
}
