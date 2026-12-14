/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:38"
 * @version 0.1.0-alpha01
 * @description 苹果本地认证仅允许生物识别策略。
 */
package io.github.asasa868.dusk.auth.biometric

import io.github.asasa868.dusk.core.system.*
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.LocalAuthentication.*
import kotlin.coroutines.resume

/** 每次调用使用新上下文，取消时立即失效。 */
public actual fun platformBiometric(host: Any?): DuskBiometric = object : DuskBiometric {
    private val policy = LAPolicyDeviceOwnerAuthenticationWithBiometrics
    override fun canAuthenticate(): Availability = if (LAContext().canEvaluatePolicy(policy, null))
        Availability(AvailabilityKind.NATIVE) else BiometricError.NOT_ENROLLED.availability()
    override suspend fun authenticate(prompt: Prompt): BiometricResult {
        if (prompt.crypto != null) return BiometricResult.Failure(BiometricError.UNSUPPORTED)
        return suspendCancellableCoroutine { continuation ->
            val context = LAContext()
            context.localizedCancelTitle = prompt.cancel
            continuation.invokeOnCancellation { context.invalidate() }
            context.evaluatePolicy(policy, prompt.title) { success, error ->
                if (continuation.isActive) continuation.resume(when {
                    success -> BiometricResult.Success(null)
                    error?.code == -2L -> BiometricResult.Canceled
                    error?.code == -7L -> BiometricResult.Failure(BiometricError.NOT_ENROLLED)
                    error?.code == -8L -> BiometricResult.Failure(BiometricError.LOCKED)
                    else -> BiometricResult.Failure(BiometricError.FAILED)
                })
            }
        }
    }
}
