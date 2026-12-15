/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:35"
 * @version 0.1.0-alpha01
 * @description 回调错误来源、用户拒绝和重复回调独立断言。
 */
package io.github.asasa868.dusk.auth.credential

import io.github.asasa868.dusk.auth.DuskAuth
import io.github.asasa868.dusk.auth.model.*
import java.net.URI
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class BrowserTest {
    @Test fun cancelCallback() = runBlocking {
        lateinit var gateway: BrowserAuthorization
        gateway = BrowserAuthorization(URI("sample://login"), setOf(CredentialType.PASSWORD),
            { _, state -> URI("https://example.org/login?state=" + state) }) { url ->
            val query = "?" + url.query + "&error=access_denied"
            assertFalse(gateway.complete(URI("sample://wrong" + query)))
            assertTrue(gateway.complete(URI("sample://login" + query)))
            assertFalse(gateway.complete(URI("sample://login" + query)))
        }
        val auth = DuskAuth(platformCredentials(gateway))
        assertFalse(auth.availability(CredentialType.PASSKEY).available)
        assertEquals(AuthResult.Canceled, auth.signIn(SignInRequest(CredentialType.PASSWORD)))
    }
}
