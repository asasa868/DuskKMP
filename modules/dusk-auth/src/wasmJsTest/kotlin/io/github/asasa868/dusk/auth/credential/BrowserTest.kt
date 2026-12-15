/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:35"
 * @version 0.1.0-alpha01
 * @description 在安全上下文检查两种浏览器凭据接口。
 */
package io.github.asasa868.dusk.auth.credential

import io.github.asasa868.dusk.auth.DuskAuth
import io.github.asasa868.dusk.auth.model.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

private fun hasPassword(): Boolean = js("!!globalThis.PasswordCredential")
class BrowserTest {
    @Test fun passkeyRequest() = runTest {
        val auth = DuskAuth(platformCredentials())
        assertTrue(auth.availability(CredentialType.PASSKEY).available)
        assertEquals(hasPassword(), auth.availability(CredentialType.PASSWORD).available)
        assertEquals(AuthResult.Failure(AuthError.INVALID_REQUEST), auth.signIn(SignInRequest(CredentialType.PASSKEY, "{}")))
    }
}
