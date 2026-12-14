/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:35"
 * @version 0.1.0-alpha01
 * @description 用系统异常类型核对结果映射，不代替设备操作。
 */
package io.github.asasa868.dusk.auth.credential

import androidx.credentials.exceptions.*
import io.github.asasa868.dusk.auth.model.*
import kotlin.test.*

class AndroidErrorsTest {
    @Test fun providerAndCancellation() {
        assertEquals(AuthResult.Canceled, credentialError(GetCredentialCancellationException()))
        assertEquals(AuthResult.Failure(AuthError.NO_CREDENTIAL), credentialError(NoCredentialException()))
        assertEquals(AuthResult.Failure(AuthError.NO_PROVIDER), credentialError(GetCredentialProviderConfigurationException()))
    }
}
