/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 推送客户端，管理延迟注册、令牌汇聚、消息与点击分发及注销断流。
 */
package io.github.asasa868.dusk.push.client

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.system.Permission
import io.github.asasa868.dusk.core.system.PermissionRequester
import io.github.asasa868.dusk.core.system.PermissionStatus
import io.github.asasa868.dusk.push.adapter.DuskPushChannelAdapter
import io.github.asasa868.dusk.push.event.DuskPushMessage
import io.github.asasa868.dusk.push.platform.NotificationPermissionMode
import io.github.asasa868.dusk.push.platform.attachPlatformPushHost
import io.github.asasa868.dusk.push.platform.platformNotificationPermissionMode
import io.github.asasa868.dusk.push.platform.platformNotificationUnavailableReason
import io.github.asasa868.dusk.push.plugin.PushConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 通道在执行生命周期中的状态。 */
public enum class PushChannelStatus { PENDING, REGISTERED, FAILED, UNREGISTERED }

/** 兼容方案命名的客户端类型别名。 */
public typealias PushClient = DuskPushClient

/**
 * 推送客户端核心实现。
 * 激活前 register/enqueue 只进入等待表，不读取令牌、不收集流、不调用注册；
 * 激活后依次绑定通道，注销时先撤销订阅并清空令牌再等待适配器注销。
 */
public class DuskPushClient internal constructor(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val router: (String) -> Boolean = { false },
    private val autoRouteClicks: Boolean = true,
    private val permissionMode: suspend () -> NotificationPermissionMode = { platformNotificationPermissionMode() },
) {
    /** 同模块测试与门面使用的创建入口，允许注入作用域与权限模式提供器。 */
    public companion object {
        internal fun create(
            scope: CoroutineScope,
            router: (String) -> Boolean = { false },
            autoRouteClicks: Boolean = true,
            permissionMode: suspend () -> NotificationPermissionMode = { platformNotificationPermissionMode() },
        ): DuskPushClient = DuskPushClient(scope, router, autoRouteClicks, permissionMode)
    }

    private val activeState = MutableStateFlow(false)
    private val tokensState = MutableStateFlow<Map<String, String>>(emptyMap())
    private val channelsState = MutableStateFlow<Map<String, PushChannelStatus>>(emptyMap())
    private val messagesFlow = MutableSharedFlow<DuskPushMessage>(extraBufferCapacity = 64)
    private val clicksFlow = MutableSharedFlow<DuskPushMessage>(extraBufferCapacity = 64)

    private var activeScope: CoroutineScope = scope
    private var clickRouter: (String) -> Boolean = router
    private var autoRoute: Boolean = autoRouteClicks
    private val pending = LinkedHashMap<String, () -> DuskPushChannelAdapter>()
    private val bound = LinkedHashMap<String, BoundChannel>()

    /** 当前是否已经进入激活态。 */
    public val active: StateFlow<Boolean> = activeState.asStateFlow()

    /** 各通道当前令牌，未就绪或注销后不含对应键。 */
    public val tokens: StateFlow<Map<String, String>> = tokensState.asStateFlow()

    /** 各通道当前注册状态。 */
    public val channels: StateFlow<Map<String, PushChannelStatus>> = channelsState.asStateFlow()

    /** 所有已绑定通道汇聚的消息流。 */
    public val messages: SharedFlow<DuskPushMessage> = messagesFlow.asSharedFlow()

    /** 所有已绑定通道汇聚的点击流。 */
    public val clicks: SharedFlow<DuskPushMessage> = clicksFlow.asSharedFlow()

    private class BoundChannel(
        val id: String,
        val adapter: DuskPushChannelAdapter,
    ) {
        var jobs: List<Job> = emptyList()
    }

    /**
     * 注册通道适配器。激活前只保存适配器，不访问令牌不收集流；
     * 激活后若同标识已绑定则忽略。
     */
    public fun register(adapter: DuskPushChannelAdapter) {
        val id = adapter.id
        require(id.isNotBlank()) { "推送通道标识不能为空" }
        if (!activeState.value) {
            pending.remove(id)
            pending[id] = { adapter }
            channelsState.update { it + (id to PushChannelStatus.PENDING) }
            return
        }
        if (id in bound) return
        activeScope.launch(start = CoroutineStart.UNDISPATCHED) { bind(id, adapter) }
    }

    /**
     * 延迟创建通道适配器。激活前只登记工厂且不调用工厂；
     * 激活后立即创建并注册，重复标识覆盖先前排队项。
     */
    public fun enqueue(id: String, factory: () -> DuskPushChannelAdapter) {
        require(id.isNotBlank()) { "推送通道标识不能为空" }
        if (!activeState.value) {
            pending.remove(id)
            pending[id] = factory
            channelsState.update { it + (id to PushChannelStatus.PENDING) }
            return
        }
        if (id in bound) return
        activeScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val adapter = try {
                factory()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                channelsState.update { it + (id to PushChannelStatus.FAILED) }
                return@launch
            }
            bind(id, adapter)
        }
    }

    /**
     * 注销指定通道。激活前从排队表移除；
     * 激活后先取消并等待全部订阅任务、清除令牌与状态，再调用适配器注销。
     */
    public suspend fun unregister(id: String) {
        if (!activeState.value) {
            if (pending.remove(id) != null) {
                channelsState.update { it - id }
            }
            return
        }
        val entry = bound.remove(id)
        if (entry == null) {
            pending.remove(id)
            return
        }
        cancelJobs(entry)
        tokensState.update { it - id }
        channelsState.update { it + (id to PushChannelStatus.UNREGISTERED) }
        try {
            entry.adapter.unregister()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            // 适配器注销失败不改变已经撤销订阅与清空令牌的事实。
        }
    }

    /**
     * 手动分发点击地址。路由异常与未消费都返回 false，
     * 自动路由开关不影响此手动入口。
     */
    public fun handleClickUri(uri: String): Boolean {
        if (uri.isBlank()) return false
        return try {
            clickRouter(uri)
        } catch (error: CancellationException) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    /** 观察当前平台通知权限模式，用于宿主区分无需申请与通知被禁。 */
    public suspend fun notificationPermissionMode(): NotificationPermissionMode = permissionMode()

    /**
     * 按平台通知权限模式申请通知权限。
     * REQUIRED 时交给宿主权限请求器，取消异常向上传播，其余异常转为稳定失败。
     */
    public suspend fun requestNotificationPermission(requester: PermissionRequester): Outcome<PermissionStatus> =
        when (val mode = notificationPermissionMode()) {
            NotificationPermissionMode.NOT_REQUIRED -> Outcome.Value(PermissionStatus.GRANTED)
            NotificationPermissionMode.DISABLED -> Outcome.Value(PermissionStatus.DENIED)
            NotificationPermissionMode.UNAVAILABLE ->
                Outcome.Unsupported("push.notification", platformNotificationUnavailableReason())
            NotificationPermissionMode.REQUIRED -> try {
                val result = requester.requestAwait(listOf(Permission.NOTIFICATIONS))
                Outcome.Value(result[Permission.NOTIFICATIONS] ?: PermissionStatus.UNKNOWN)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                Outcome.Failure(DuskFailure("通知权限请求失败", "notification_permission_failed"))
            }
        }

    /** 由测试或宿主直接激活，沿用构造时注入的路由与开关。 */
    internal suspend fun activate() {
        activateInternal(scope, clickRouter, autoRoute, null)
    }

    /** 使用指定作用域激活，沿用构造时注入的路由与开关。 */
    internal suspend fun activate(scope: CoroutineScope) {
        activateInternal(scope, clickRouter, autoRoute, null)
    }

    /** 按插件配置激活，沿用构造时注入的作用域。 */
    internal suspend fun activate(config: PushConfig) {
        activateInternal(scope, config.router, config.autoRouteClicks, config.host)
    }

    /** 由延迟插件调用，启用客户端并按等待表顺序实例化及绑定通道。 */
    internal suspend fun activate(scope: CoroutineScope, config: PushConfig) {
        activateInternal(scope, config.router, config.autoRouteClicks, config.host)
    }

    private suspend fun activateInternal(
        scope: CoroutineScope,
        router: (String) -> Boolean,
        autoRouteClicks: Boolean,
        host: Any?,
    ) {
        if (host != null) attachPlatformPushHost(host)
        clickRouter = router
        autoRoute = autoRouteClicks
        if (activeState.value) return
        activeScope = scope
        activeState.value = true
        val queued = pending.toList()
        pending.clear()
        for ((id, factory) in queued) {
            val adapter = try {
                factory()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                channelsState.update { it + (id to PushChannelStatus.FAILED) }
                continue
            }
            bind(id, adapter)
        }
    }

    /** 由运行时关闭调用，撤销全部订阅、清空令牌并等待适配器注销。 */
    internal suspend fun deactivate() {
        if (!activeState.value) return
        activeState.value = false
        val entries = bound.values.toList()
        bound.clear()
        for (entry in entries) {
            cancelJobs(entry)
            tokensState.update { it - entry.id }
            channelsState.update { it + (entry.id to PushChannelStatus.UNREGISTERED) }
            try {
                entry.adapter.unregister()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                // 已取消订阅，平台注销异常不阻断其余通道清理。
            }
        }
    }

    private suspend fun bind(id: String, adapter: DuskPushChannelAdapter) {
        if (id in bound) return
        val entry = BoundChannel(id, adapter)
        bound[id] = entry
        channelsState.update { it + (id to PushChannelStatus.PENDING) }
        val tokenJob = activeScope.launch(start = CoroutineStart.UNDISPATCHED) {
            adapter.token.collect { value ->
                if (bound[id] === entry) {
                    tokensState.update { current ->
                        if (value == null) current - id else current + (id to value)
                    }
                }
            }
        }
        val messageJob = activeScope.launch(start = CoroutineStart.UNDISPATCHED) {
            adapter.messages.collect { message ->
                if (bound[id] === entry) messagesFlow.emit(message)
            }
        }
        val clickJob = activeScope.launch(start = CoroutineStart.UNDISPATCHED) {
            adapter.clicks.collect { click ->
                if (bound[id] === entry) handleClickEvent(click)
            }
        }
        entry.jobs = listOf(tokenJob, messageJob, clickJob)
        try {
            adapter.register()
            if (bound[id] === entry) {
                channelsState.update { it + (id to PushChannelStatus.REGISTERED) }
            }
        } catch (error: CancellationException) {
            failChannel(id, entry)
            throw error
        } catch (_: Throwable) {
            failChannel(id, entry)
        }
    }

    private suspend fun failChannel(id: String, entry: BoundChannel) {
        cancelJobs(entry)
        if (bound[id] === entry) bound.remove(id)
        tokensState.update { it - id }
        channelsState.update { it + (id to PushChannelStatus.FAILED) }
    }

    private suspend fun cancelJobs(entry: BoundChannel) {
        entry.jobs.forEach { it.cancel() }
        entry.jobs.forEach { it.join() }
        entry.jobs = emptyList()
    }

    private suspend fun handleClickEvent(click: DuskPushMessage) {
        clicksFlow.emit(click)
        val uri = click.clickUri
        if (autoRoute && !uri.isNullOrBlank()) handleClickUri(uri)
    }
}
