/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:35"
 * @version 0.1.0-alpha01
 * @description 逐次探测类型并区分用户取消和协程取消。
 */
package io.github.asasa868.dusk.auth.credential

import io.github.asasa868.dusk.auth.DuskAuth
import io.github.asasa868.dusk.auth.model.*
import io.github.asasa868.dusk.core.system.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class AuthTest {
    @Test fun separateCapabilities() = runTest {
        var blocked = true
        val auth = DuskAuth(object : DuskAuthGateway {
            override fun availability(type: CredentialType) = when {
                type == CredentialType.PASSKEY -> unavailable(AuthError.NO_PROVIDER)
                blocked -> unavailable(AuthError.SECURITY_UPDATE_REQUIRED)
                else -> Availability(AvailabilityKind.NATIVE)
            }
            override suspend fun signIn(request: SignInRequest): AuthResult = throw CancellationException()
        })
        val password = SignInRequest(CredentialType.PASSWORD)
        assertEquals(AuthResult.Failure(AuthError.NO_PROVIDER), auth.signIn(SignInRequest(CredentialType.PASSKEY)))
        assertEquals(AuthResult.Failure(AuthError.SECURITY_UPDATE_REQUIRED), auth.signIn(password))
        blocked = false
        assertFailsWith<CancellationException> { auth.signIn(password) }
        auth.close()
        assertFailsWith<IllegalStateException> { auth.signIn(password) }
    }
}
