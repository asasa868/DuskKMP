/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:32"
 * @version 0.1.0-alpha01
 * @description 只允许显式注册的页面解码器并记录回退缘由。
 */
package io.github.asasa868.dusk.navigation.payload

import io.github.asasa868.dusk.navigation.h5.*
import io.github.asasa868.dusk.navigation.route.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/** 指令参数只接受对象，禁止按类名反射。 */
@Serializable
public data class RoutePayload(public val page: String, public val params: JsonObject? = null)

/** 成功表示已解析，忽略可携带回退前的错误。 */
public sealed interface RouteResolution {
    public data class Success(public val route: DuskRoute, public val fallbackFrom: RouteResolution? = null) : RouteResolution
    public data object UnknownPage : RouteResolution
    public data object InvalidParams : RouteResolution
    public data class Ignored(public val reason: RouteResolution? = null) : RouteResolution
}

/** 注册表属于宿主，新注册同名页面必须先注销。 */
public class DuskRouteRegistry {
    private val entries = MutableStateFlow<Map<String, (JsonObject?) -> DuskRoute>>(emptyMap())
    /** 标识非法或重复时拒绝。 */
    public fun register(page: String, decoder: (JsonObject?) -> DuskRoute) {
        require(validId(page))
        entries.update { require(page !in it); it + (page to decoder) }
    }
    /** 注销不存在的页面无副作用。 */
    public fun unregister(page: String) { entries.update { it - page } }
    /** 未注册页面与解码失败保留不同结果。 */
    public fun resolve(payload: RoutePayload): RouteResolution {
        if (!validId(payload.page)) return RouteResolution.InvalidParams
        val decoder = entries.value[payload.page] ?: return RouteResolution.UnknownPage
        return try { RouteResolution.Success(decoder(payload.params)) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { RouteResolution.InvalidParams }
    }
    /** 严格解析完整指令，不丢弃未知字段。 */
    public fun decode(json: String): RouteResolution = try { resolve(Json.decodeFromString<RoutePayload>(json)) }
    catch (cancel: CancellationException) { throw cancel }
    catch (_: IllegalArgumentException) { RouteResolution.InvalidParams }
}

internal fun RouteResolution.fallback(policy: String?, allowed: (DuskRoute) -> Boolean): RouteResolution {
    if (this is RouteResolution.Success && allowed(route)) return this
    val reason = if (this is RouteResolution.Success) RouteResolution.UnknownPage else this
    val route = when (policy) {
        null -> return reason
        "home" -> DuskRoute.Home
        "ignore" -> return RouteResolution.Ignored(reason)
        else -> DuskH5Route(policy, ExternalPolicy.BLOCK)
    }
    return if (allowed(route)) RouteResolution.Success(route, reason) else RouteResolution.Ignored(reason)
}
