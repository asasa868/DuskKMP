/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:38"
 * @version 0.1.0-alpha01
 * @description 核对系统错误分型，设备能力另行取证。
 */
package io.github.asasa868.dusk.auth.biometric

import androidx.biometric.BiometricPrompt
import kotlin.test.*

class AndroidBiometricTest {
    @Test fun lockoutAndEnrollment() {
        assertEquals(BiometricResult.Failure(BiometricError.LOCKED), biometricError(BiometricPrompt.ERROR_LOCKOUT))
        assertEquals(BiometricResult.Failure(BiometricError.PERMANENTLY_LOCKED), biometricError(BiometricPrompt.ERROR_LOCKOUT_PERMANENT))
        assertEquals(BiometricResult.Failure(BiometricError.NOT_ENROLLED), biometricError(BiometricPrompt.ERROR_NO_BIOMETRICS))
        assertEquals(BiometricResult.Failure(BiometricError.SECURITY_UPDATE_REQUIRED), biometricError(BiometricPrompt.ERROR_SECURITY_UPDATE_REQUIRED))
        assertEquals(BiometricResult.Canceled, biometricError(BiometricPrompt.ERROR_NEGATIVE_BUTTON))
    }
}
