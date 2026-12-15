/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:34"
 * @version 0.1.0-alpha01
 * @description 运行时认证门面按次探测能力。
 */
package io.github.asasa868.dusk.auth

import io.github.asasa868.dusk.auth.credential.*
import io.github.asasa868.dusk.auth.model.*
import io.github.asasa868.dusk.auth.plugin.AuthPlugin
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.system.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow

/** 访问当前运行时安装的认证服务。 */
public fun DuskRuntime.auth(): DuskAuth = service(AuthPlugin.key)

/** 认证失败对外只返回稳定类别。 */
public class DuskAuth(private val gateway: DuskAuthGateway) : DuskService(), DuskAuthGateway {
    private val closed = MutableStateFlow(false)
    override fun availability(type: CredentialType): Availability {
        ensureServiceActive()
        check(!closed.value)
        return gateway.availability(type)
    }
    override suspend fun signIn(request: SignInRequest): AuthResult {
        val status = availability(request.type)
        if (!status.available) return AuthResult.Failure(AuthError.entries.find { it.name.lowercase() == status.reason }
            ?: if (status.kind == AvailabilityKind.UNSUPPORTED) AuthError.UNSUPPORTED else AuthError.NO_PROVIDER)
        return try { gateway.signIn(request) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: IllegalArgumentException) { AuthResult.Failure(AuthError.INVALID_REQUEST) }
        catch (_: Exception) { AuthResult.Failure(AuthError.FAILED) }
    }
    override suspend fun close() { closed.value = true }
}
