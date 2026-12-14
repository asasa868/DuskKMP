/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:34"
 * @version 0.1.0-alpha01
 * @description 统一系统凭据选择与能力探测。
 */
package io.github.asasa868.dusk.auth.credential

import io.github.asasa868.dusk.auth.model.*
import io.github.asasa868.dusk.core.system.*

/** 支持宿主注入认证提供方。 */
public interface DuskAuthGateway {
    /** 实时查询指定类型。 */
    public fun availability(type: CredentialType): Availability
    /** 发起一次系统选择，调用者取消时释放请求。 */
    public suspend fun signIn(request: SignInRequest): AuthResult
}

/** 宿主拥有网关及其展示上下文。 */
public data class DuskAuthConfig(public val gateway: DuskAuthGateway)

/** 使用当前平台的活动、浏览器配置或授权窗口。 */
public expect fun platformCredentials(host: Any? = null): DuskAuthGateway

internal fun unavailable(error: AuthError): Availability = Availability(
    if (error == AuthError.UNSUPPORTED) AvailabilityKind.UNSUPPORTED else AvailabilityKind.NOT_CONFIGURED,
    error.name.lowercase(),
)
