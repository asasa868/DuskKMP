/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 真实服务端响应经桌面客户端落入独立加密仓，清除后重开不可恢复。
 */
package io.github.asasa868.dusk.session.cookie

import io.github.asasa868.dusk.core.*
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import io.github.asasa868.dusk.storage.crypto.*
import io.github.asasa868.dusk.storage.plugin.*
import io.github.asasa868.dusk.network.createPlatformHttpClient
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.request.get
import java.io.File

class DesktopSessionTest {
    @Test fun encryptedRestartAndLogout() = runBlocking<Unit> {
        val location = desktopStorage(File("build/session-" + System.nanoTime()))
        val secrets = mutableMapOf<String, ByteArray>()
        val keys = DesktopKeys { alias, create -> secrets.getOrPut(alias, create).copyOf() }
        val url = "http://127.0.0.1:18891/fixture/session"
        for (phase in 0..2) {
            val runtime = StorageRuntime(location)
            val service = DuskSession(SecureStores(runtime), keys)
            try {
                val jar = (service.encrypted("test") as Outcome.Value).value
                assertSame(jar, (service.encrypted("test") as Outcome.Value).value)
                val other = (service.encrypted("other") as Outcome.Value).value
                assertTrue(other.loadForRequest(url).isEmpty())
                val client = createPlatformHttpClient { install(HttpCookies) { storage = jar.cookiesStorage() } }
                try {
                    if (phase == 0) {
                        assertEquals(401, client.get(url).status.value)
                        assertEquals(200, client.get("$url/start").status.value)
                        assertIs<Outcome.Value<Unit>>(jar.flush())
                        val raw = runtime.store("secure_v1_session_test")
                        assertFalse(checkNotNull(raw.get("cookies")).contains("active"))
                    }
                    assertEquals(if (phase < 2) 200 else 401, client.get(url).status.value)
                    if (phase == 1) assertIs<Outcome.Value<Unit>>(jar.clear())
                } finally { client.close() }
            } finally { service.close(); runtime.close() }
        }
    }
    @Test fun importsOnlyLegalDomains() = runTest {
        val jar = PersistentSession(MemoryKeyValueStore())
        try {
            jar.saveFromResponse("https://a.example.co.uk/app", listOf(Cookie("a", "x", domain = "example.co.uk"),
                Cookie("b", "y", domain = "co.uk")))
            assertEquals("a", jar.cookiesStorage().get(Url("https://b.example.co.uk/")).single().name)
            assertTrue(jar.loadForRequest("https://badexample.co.uk/").isEmpty())
        } finally { jar.close() }
    }
}
