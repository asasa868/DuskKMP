/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 验证原生客户端主机限定、父域和安全路径。
 */
package io.github.asasa868.dusk.session.cookie

import io.github.asasa868.dusk.core.*
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import okhttp3.HttpUrl.Companion.toHttpUrl

class AndroidCookiesTest {
    @Test fun jarUsesActualTarget() = runTest {
        val store = PersistentSession(MemoryKeyValueStore())
        val jar = store.cookieJar()
        val url = "https://a.example.com/app".toHttpUrl()
        try {
            jar.saveFromResponse(url, listOf(
                okhttp3.Cookie.Builder().name("a").value("x").hostOnlyDomain(url.host).httpOnly().build(),
                okhttp3.Cookie.Builder().name("b").value("y").domain("example.com").secure().build(),
            ))
            assertTrue(jar.loadForRequest(url).single { it.name == "a" }.hostOnly)
            assertEquals("b", jar.loadForRequest("https://b.example.com/".toHttpUrl()).single().name)
            assertTrue(jar.loadForRequest("https://example.net/".toHttpUrl()).isEmpty())
            assertIs<Outcome.Unsupported>(DuskSession().managedSession())
        } finally { store.close() }
    }
}
