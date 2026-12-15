/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:34"
 * @version 0.1.0-alpha01
 * @description 安全上下文中分别调用公钥认证和密码选择器。
 */
package io.github.asasa868.dusk.auth.credential

import io.github.asasa868.dusk.auth.model.*
import io.github.asasa868.dusk.core.system.*
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.js.JsAny

private fun supported(passkey: Boolean): Boolean = js("!!(globalThis.isSecureContext && navigator.credentials?.get && (passkey ? globalThis.PublicKeyCredential?.parseRequestOptionsFromJSON && PublicKeyCredential.prototype.toJSON : globalThis.PasswordCredential))")
private fun abort(handle: JsAny): Unit = js("handle.abort()")
private fun select(passkey: Boolean, options: String, done: (String, String, String) -> Unit): JsAny = js("""
(() => {
    const handle = new AbortController();
    (async () => {
        try {
            const request = passkey ? {publicKey:PublicKeyCredential.parseRequestOptionsFromJSON(JSON.parse(options))} : {password:true};
            const item = await navigator.credentials.get({...request, signal:handle.signal, mediation:'required'});
            if (!item) done('empty','','');
            else if (passkey) done('key',JSON.stringify(item.toJSON()),'');
            else done('password',item.id,item.password);
        } catch (error) { done(error.name,'',''); }
    })();
    return handle;
})()
""")

/** 浏览器凭据不需要额外宿主对象。 */
public actual fun platformCredentials(host: Any?): DuskAuthGateway = BrowserCredentials

private object BrowserCredentials : DuskAuthGateway {
    override fun availability(type: CredentialType): Availability = if (supported(type == CredentialType.PASSKEY))
        Availability(AvailabilityKind.SUBSTITUTE) else unavailable(AuthError.UNSUPPORTED)
    override suspend fun signIn(request: SignInRequest): AuthResult = suspendCancellableCoroutine { continuation ->
        val handle = select(request.type == CredentialType.PASSKEY, request.requestJson.orEmpty()) { code, value, password ->
            val result = when (code) {
                "password" -> AuthResult.Password(value, password)
                "key" -> AuthResult.Passkey(value)
                "NotAllowedError", "AbortError" -> AuthResult.Canceled
                "empty", "NotFoundError" -> AuthResult.Failure(AuthError.NO_CREDENTIAL)
                "NotSupportedError" -> AuthResult.Failure(AuthError.UNSUPPORTED)
                "SyntaxError", "TypeError", "EncodingError", "SecurityError" -> AuthResult.Failure(AuthError.INVALID_REQUEST)
                else -> AuthResult.Failure(AuthError.FAILED)
            }
            if (continuation.isActive) continuation.resume(result)
        }
        continuation.invokeOnCancellation { abort(handle) }
    }
}
