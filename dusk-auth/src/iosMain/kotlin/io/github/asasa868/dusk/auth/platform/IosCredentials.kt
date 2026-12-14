/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:35"
 * @version 0.1.0-alpha01
 * @description 通过苹果授权服务构造请求，由宿主窗口管理授权委托。
 */
package io.github.asasa868.dusk.auth.credential

import io.github.asasa868.dusk.auth.model.*
import io.github.asasa868.dusk.core.system.*
import platform.AuthenticationServices.*
import platform.Foundation.NSData

/** 宿主解析服务器挑战并持有展示上下文至委托返回。 */
public interface AuthorizationWindow {
    public val relyingParty: String
    public fun challenge(json: String): NSData
    public suspend fun present(controller: ASAuthorizationController): AuthResult
}

/** 分类型构造系统凭据请求。 */
public actual fun platformCredentials(host: Any?): DuskAuthGateway = object : DuskAuthGateway {
    private val window = host as? AuthorizationWindow
    override fun availability(type: CredentialType): Availability = if (window == null ||
        (type == CredentialType.PASSKEY && window.relyingParty.isBlank())) unavailable(AuthError.NO_PROVIDER)
        else Availability(AvailabilityKind.NATIVE)
    override suspend fun signIn(request: SignInRequest): AuthResult {
        val presenter = window ?: return AuthResult.Failure(AuthError.NO_PROVIDER)
        val option = when (request.type) {
            CredentialType.PASSWORD -> ASAuthorizationPasswordProvider().createRequest()
            CredentialType.PASSKEY -> ASAuthorizationPlatformPublicKeyCredentialProvider(presenter.relyingParty)
                .createCredentialAssertionRequestWithChallenge(presenter.challenge(requireNotNull(request.requestJson)))
        }
        return presenter.present(ASAuthorizationController(listOf(option)))
    }
}
