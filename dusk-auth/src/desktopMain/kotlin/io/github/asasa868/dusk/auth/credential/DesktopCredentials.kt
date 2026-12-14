/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:35"
 * @version 0.1.0-alpha01
 * @description 桌面授权通过系统浏览器打开，回调与当次请求绑定。
 */
package io.github.asasa868.dusk.auth.credential

import io.github.asasa868.dusk.auth.model.*
import io.github.asasa868.dusk.core.system.*
import java.awt.Desktop
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap

/** 宿主负责应用链接注册、授权地址及服务端交换，回调交给本实例。 */
public class BrowserAuthorization(
    private val callback: URI,
    types: Set<CredentialType>,
    private val authorization: (CredentialType, String) -> URI,
    private val browse: ((URI) -> Unit)? = null,
) : DuskAuthGateway {
    private val allowed = types.toSet()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<AuthResult>>()
    init { require(callback.isAbsolute && callback.host != null && callback.rawQuery == null && callback.fragment == null) }

    override fun availability(type: CredentialType): Availability = when {
        type !in allowed -> unavailable(AuthError.UNSUPPORTED)
        browse != null || Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE) ->
            Availability(AvailabilityKind.SUBSTITUTE)
        else -> unavailable(AuthError.NO_PROVIDER)
    }
    override suspend fun signIn(request: SignInRequest): AuthResult {
        val state = UUID.randomUUID().toString()
        val url = authorization(request.type, state)
        require(url.scheme == "https" && url.host != null && url.userInfo == null)
        val result = CompletableDeferred<AuthResult>()
        pending[state] = result
        return try {
            withContext(Dispatchers.IO) { if (browse != null) browse.invoke(url) else Desktop.getDesktop().browse(url) }
            withTimeoutOrNull(120_000) { result.await() } ?: AuthResult.Canceled
        } finally { pending.remove(state); result.cancel() }
    }

    /** 只接收精确匹配的回调，过期和重复回调返回假。 */
    public fun complete(uri: URI): Boolean {
        if (uri.toASCIIString().substringBefore('?') != callback.toASCIIString() || uri.fragment != null) return false
        val params = mutableMapOf<String, String>()
        for (field in uri.rawQuery?.split('&') ?: return false) {
            val key = field.substringBefore('=')
            if (params.put(key, field.substringAfter('=', "")) != null) return false
        }
        val result = when {
            params["error"] == "access_denied" -> AuthResult.Canceled
            "error" in params -> AuthResult.Failure(AuthError.FAILED)
            !params["code"].isNullOrBlank() -> AuthResult.AuthorizationCode(java.net.URLDecoder.decode(params.getValue("code"), "UTF-8"))
            else -> return false
        }
        return pending[params["state"] ?: return false]?.complete(result) == true
    }
}

/** 桌面需要宿主提供已配置的浏览器授权入口。 */
public actual fun platformCredentials(host: Any?): DuskAuthGateway = host as? BrowserAuthorization ?: object : DuskAuthGateway {
    override fun availability(type: CredentialType): Availability = unavailable(AuthError.NO_PROVIDER)
    override suspend fun signIn(request: SignInRequest): AuthResult = AuthResult.Failure(AuthError.NO_PROVIDER)
}
