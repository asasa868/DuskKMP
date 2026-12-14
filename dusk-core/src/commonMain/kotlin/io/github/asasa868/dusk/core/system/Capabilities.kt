package io.github.asasa868.dusk.core.system

import io.github.asasa868.dusk.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 操作的实时可用性。 */
public enum class AvailabilityKind { NATIVE, SUBSTITUTE, PERMISSION_REQUIRED, NOT_CONFIGURED, UNSUPPORTED }
/** 未支持时包含稳定原因码。 */
public data class Availability(val kind: AvailabilityKind, val reason: String? = null) {
    public val available: Boolean get() = kind == AvailabilityKind.NATIVE || kind == AvailabilityKind.SUBSTITUTE
}
/** 每次查询都由当前平台重新判断。 */
public fun interface CapabilityProvider { public fun status(id: String, operation: String): Availability }
/** 获取当前平台探测器。 */
public expect fun platformCapabilities(): CapabilityProvider
internal val native = Availability(AvailabilityKind.NATIVE)
internal val substitute = Availability(AvailabilityKind.SUBSTITUTE)
internal val permissionRequired = Availability(AvailabilityKind.PERMISSION_REQUIRED, "permission_required")
internal val unsupported = Availability(AvailabilityKind.UNSUPPORTED, "platform_unsupported")
internal val unconfigured = Availability(AvailabilityKind.NOT_CONFIGURED, "adapter_missing")

/** 仅在宿主提供真实内存回调时发布。 */
public data class TrimEvent(val level: Int)
/** 应用进入前后台和内存回收事件。 */
public interface AppEvents : DuskResource {
    public val foreground: StateFlow<Boolean>
    public val memoryTrim: Flow<TrimEvent>
}
/** 链路类型不代表互联网可达。 */
public enum class NetworkType { UNKNOWN, NONE, WIFI, CELLULAR, ETHERNET, OTHER }
/** 未启动或无法读取时连接状态为空。 */
public interface NetworkMonitor {
    public val isConnected: StateFlow<Boolean?>
    public val type: StateFlow<NetworkType>
    /** 在平台事件线程启动监听，重复调用幂等。 */
    public fun start()
    /** 释放监听并清空状态。 */
    public fun stop()
}
/** 授权按操作区分，文件读写必须经用户选择。 */
public enum class Permission { CAMERA, MICROPHONE, NOTIFICATIONS, LOCAL_NETWORK, READ_FILE, WRITE_FILE }
/** 无法确定永久拒绝时保留未知。 */
public enum class PermissionStatus { GRANTED, DENIED, PERMANENTLY_DENIED, UNKNOWN, UNSUPPORTED }
/** 同一宿主的权限面板串行打开。 */
public abstract class PermissionRequester {
    private val lock = Mutex()
    /** 顺序请求并按原键返回结果。 */
    public suspend fun requestAwait(keys: List<Permission>): Map<Permission, PermissionStatus> = lock.withLock {
        keys.distinct().associateWith { request(it) }
    }
    /** 执行平台授权。 */
    protected abstract suspend fun request(key: Permission): PermissionStatus
    /** 无原生入口时返回明确的操作标识。 */
    public open fun openSettings(): Outcome<Unit> = Outcome.Unsupported("permission.settings", "settings_unavailable")
}

/** 只在宿主声明的目标内编解码页面参数和结果。 */
public class PageContract<I, O>(public val id: String, public val encode: (I) -> String, public val decode: (String) -> O) {
    init { require(id.matches(Regex("[a-zA-Z0-9._-]{1,100}"))) }
}
/** 以宿主为边界管理页面，所有栈操作在界面线程执行。 */
public abstract class PageLauncher {
    /** 等待返回并解码，取消不转换为业务异常。 */
    public suspend fun <I, O> to(contract: PageContract<I, O>, input: I): Outcome<O> = try {
        when (val result = launch(contract.id, contract.encode(input))) {
            is Outcome.Value -> Outcome.Value(contract.decode(result.value))
            is Outcome.Failure -> result
            is Outcome.Unsupported -> result
        }
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        Outcome.Failure(DuskFailure("页面调用失败", "page_failed"))
    }
    /** 交给宿主的页面适配器。 */
    protected abstract suspend fun launch(id: String, payload: String): Outcome<String>
    /** 只替换本宿主拥有的页面。 */
    public fun <I, O> offAll(contract: PageContract<I, O>, input: I): Boolean = replace(contract.id, contract.encode(input))
    /** 用指定页面替换当前栈。 */
    protected abstract fun replace(id: String, payload: String): Boolean
    /** 无已管理页面时返回假。 */
    public abstract fun back(): Boolean
}
