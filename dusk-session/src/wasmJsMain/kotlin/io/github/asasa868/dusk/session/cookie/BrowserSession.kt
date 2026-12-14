/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 浏览器随同源请求携带会话，只有服务端明确确认才算登出。
 */
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package io.github.asasa868.dusk.session.cookie

import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.DuskFailure
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

internal actual val browserManaged: Boolean = true
internal actual fun allowedDomain(domain: String): Boolean = false
internal actual fun managed(path: String): Outcome<ManagedSession> = Outcome.Value(BrowserSession(path))

private fun logout(path: String, done: (Boolean) -> Unit): Unit = js("""
fetch(path, {method:'POST', credentials:'same-origin', mode:'same-origin', redirect:'error', cache:'no-store'})
    .then(response => done(response.status === 204), () => done(false))
""")

private class BrowserSession(private val path: String) : ManagedSession {
    override suspend fun clear(domain: String?): Outcome<Unit> {
        if (domain != null) return Outcome.Unsupported("session.domain", "浏览器只允许服务端清除当前会话")
        val confirmed = suspendCancellableCoroutine<Boolean> { cont -> logout(path) { cont.resume(it) } }
        return if (confirmed) Outcome.Value(Unit)
        else Outcome.Failure(DuskFailure("服务端尚未确认登出", "session_logout_pending"))
    }
    override suspend fun flush(): Outcome<Unit> = Outcome.Unsupported("session.flush", "浏览器托管会话不可强制刷盘")
}
