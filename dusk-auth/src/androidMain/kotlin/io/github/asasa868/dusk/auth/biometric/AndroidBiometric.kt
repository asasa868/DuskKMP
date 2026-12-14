/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:38"
 * @version 0.1.0-alpha01
 * @description 在片段内展示系统认证并传递密码学句柄。
 */
package io.github.asasa868.dusk.auth.biometric

import android.os.Handler
import android.os.Looper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import io.github.asasa868.dusk.core.system.*
import java.security.Signature
import javax.crypto.Cipher
import javax.crypto.Mac
import kotlin.coroutines.resume
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*

/** 片段仅由当前宿主持有。 */
public actual fun platformBiometric(host: Any?): DuskBiometric = AndroidBiometric(host as? Fragment)

internal fun biometricError(code: Int): BiometricResult = when (code) {
    BiometricPrompt.ERROR_CANCELED, BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_NEGATIVE_BUTTON -> BiometricResult.Canceled
    BiometricPrompt.ERROR_LOCKOUT -> BiometricResult.Failure(BiometricError.LOCKED)
    BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> BiometricResult.Failure(BiometricError.PERMANENTLY_LOCKED)
    BiometricPrompt.ERROR_NO_BIOMETRICS -> BiometricResult.Failure(BiometricError.NOT_ENROLLED)
    BiometricPrompt.ERROR_SECURITY_UPDATE_REQUIRED -> BiometricResult.Failure(BiometricError.SECURITY_UPDATE_REQUIRED)
    else -> BiometricResult.Failure(BiometricError.FAILED)
}

private class AndroidBiometric(private val fragment: Fragment?) : DuskBiometric {
    private val mutex = Mutex()
    private fun problem(): BiometricError? {
        val context = fragment?.context ?: return BiometricError.NO_HOST
        return when (BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG)) {
            BiometricManager.BIOMETRIC_SUCCESS -> null
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricError.NOT_ENROLLED
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> BiometricError.SECURITY_UPDATE_REQUIRED
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricError.UNSUPPORTED
            else -> BiometricError.FAILED
        }
    }
    override fun canAuthenticate(): Availability = problem()?.availability() ?: Availability(AvailabilityKind.NATIVE)
    override suspend fun authenticate(prompt: Prompt): BiometricResult = withContext(Dispatchers.Main.immediate) {
        mutex.withLock {
            problem()?.let { return@withLock BiometricResult.Failure(it) }
            val owner = requireNotNull(fragment)
            val info = BiometricPrompt.PromptInfo.Builder().setTitle(prompt.title).setNegativeButtonText(prompt.cancel)
                .setAllowedAuthenticators(BIOMETRIC_STRONG).build()
            val crypto = when (val value = prompt.crypto) {
                null -> null
                is Cipher -> BiometricPrompt.CryptoObject(value)
                is Signature -> BiometricPrompt.CryptoObject(value)
                is Mac -> BiometricPrompt.CryptoObject(value)
                else -> throw IllegalArgumentException("不支持的密码学对象")
            }
            suspendCancellableCoroutine<BiometricResult> { continuation ->
                val panel = BiometricPrompt(owner, ContextCompat.getMainExecutor(owner.requireContext()),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            if (continuation.isActive) continuation.resume(biometricError(errorCode))
                        }
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            val item = result.cryptoObject
                            val handle = item?.cipher ?: item?.signature ?: item?.mac
                            if (continuation.isActive) continuation.resume(if (crypto != null && handle == null)
                                BiometricResult.Failure(BiometricError.FAILED) else BiometricResult.Success(handle))
                        }
                    })
                continuation.invokeOnCancellation { Handler(Looper.getMainLooper()).post { panel.cancelAuthentication() } }
                if (crypto == null) panel.authenticate(info) else panel.authenticate(info, crypto)
            }
        }
    }
}
