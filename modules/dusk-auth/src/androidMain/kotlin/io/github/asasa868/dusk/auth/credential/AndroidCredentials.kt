/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:34"
 * @version 0.1.0-alpha01
 * @description 系统凭据管理器按请求选择单一凭据类型。
 */
package io.github.asasa868.dusk.auth.credential

import android.app.Activity
import android.os.Build
import androidx.credentials.*
import androidx.credentials.exceptions.*
import io.github.asasa868.dusk.auth.model.*
import io.github.asasa868.dusk.core.system.*

/** 活动仅在宿主可交互时提供。 */
public actual fun platformCredentials(host: Any?): DuskAuthGateway = AndroidCredentials(host as? Activity)

internal fun credentialError(error: GetCredentialException): AuthResult = when (error) {
    is GetCredentialCancellationException -> AuthResult.Canceled
    is NoCredentialException -> AuthResult.Failure(AuthError.NO_CREDENTIAL)
    is GetCredentialProviderConfigurationException -> AuthResult.Failure(AuthError.NO_PROVIDER)
    is GetCredentialUnsupportedException -> AuthResult.Failure(AuthError.UNSUPPORTED)
    else -> AuthResult.Failure(AuthError.FAILED)
}

private class AndroidCredentials(private val activity: Activity?) : DuskAuthGateway {
    override fun availability(type: CredentialType): Availability = when {
        Build.VERSION.SDK_INT < 28 -> unavailable(AuthError.UNSUPPORTED)
        activity == null || activity.isFinishing || activity.isDestroyed -> unavailable(AuthError.NO_PROVIDER)
        Build.VERSION.SDK_INT >= 34 && activity.getSystemService(android.credentials.CredentialManager::class.java) == null ->
            unavailable(AuthError.NO_PROVIDER)
        Build.VERSION.SDK_INT < 34 && runCatching {
            Class.forName("androidx.credentials.playservices.CredentialProviderPlayServicesImpl", false, activity?.classLoader)
        }.isFailure -> unavailable(AuthError.NO_PROVIDER)
        else -> Availability(AvailabilityKind.NATIVE)
    }
    override suspend fun signIn(request: SignInRequest): AuthResult {
        val context = activity ?: return AuthResult.Failure(AuthError.NO_PROVIDER)
        val option = when (request.type) {
            CredentialType.PASSWORD -> GetPasswordOption()
            CredentialType.PASSKEY -> GetPublicKeyCredentialOption(requireNotNull(request.requestJson))
        }
        return try {
            val response = CredentialManager.create(context).getCredential(context, GetCredentialRequest(listOf(option)))
            when (val item = response.credential) {
                is PasswordCredential -> AuthResult.Password(item.id, item.password)
                is PublicKeyCredential -> AuthResult.Passkey(item.authenticationResponseJson)
                else -> AuthResult.Failure(AuthError.UNSUPPORTED)
            }
        } catch (error: GetCredentialException) { credentialError(error) }
    }
}
