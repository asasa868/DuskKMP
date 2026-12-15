/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 验证浏览器托管会话、服务端确认和应用仓缺失原因。
 */
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package io.github.asasa868.dusk.session.cookie

import io.github.asasa868.dusk.core.*
import io.ktor.http.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import kotlin.coroutines.*

private fun get(path: String, done: (Int) -> Unit): Unit = js("fetch(path).then(r=>done(r.status),()=>done(0))")
private suspend fun status(path: String): Int = suspendCoroutine { cont -> get(path) { cont.resume(it) } }
private fun visible(): Boolean = js("document.cookie.includes('fixture=')")

class ManagedTest {
    @Test fun serverConfirmsLogout() = runTest {
        val url = "/fixture/session"
        val session = (DuskSession(logoutPath = "$url/logout").managedSession() as Outcome.Value).value
        assertEquals(200, status("$url/start"))
        assertFalse(visible())
        assertEquals(200, status(url))
        val failed = (DuskSession(logoutPath = "$url/missing").managedSession() as Outcome.Value).value
        assertEquals("session_logout_pending", (failed.clear() as Outcome.Failure).failure.code)
        assertEquals(200, status(url))
        assertIs<Outcome.Value<Unit>>(session.clear())
        assertEquals(401, status(url))
    }
    @Test fun encryptedAndFlushUnavailable() = runTest {
        val service = DuskSession()
        assertEquals("platform_unsupported", (service.encrypted("test") as Outcome.Unsupported).failure.code)
        val session = (service.managedSession() as Outcome.Value).value
        assertEquals("platform_unsupported", (session.flush() as Outcome.Unsupported).failure.code)
        assertFails { DuskSession(logoutPath = "//other.org/logout").managedSession() }
    }
}
