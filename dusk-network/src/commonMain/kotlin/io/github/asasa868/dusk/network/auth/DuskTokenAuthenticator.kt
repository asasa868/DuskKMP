/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:42"
 * @version 0.1.0-alpha01
 * @description 按登录代次合并刷新，外部登录和退出使旧请求失效。
 */
package io.github.asasa868.dusk.network.auth

import io.github.asasa868.dusk.network.http.HttpResult
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlin.coroutines.*

private class Refresh(val owner: DuskTokenAuthenticator) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<Refresh>
}

public class DuskTokenAuthenticator(
    initialToken: String?, private val refresh: suspend (String) -> String?,
    private val expired: () -> Unit = {},
    private val rejected: (HttpResult<*>) -> Boolean = {
        it is HttpResult.NetworkFailure && it.failure.code == "http_401" || it is HttpResult.ApiFailure && it.code == "-1001"
    },
) {
    private class Session(val value: String?, val generation: Long)
    private val state = MutableStateFlow(Session(initialToken, 0))
    private val gate = Mutex()
    public val token: String? get() = state.value.value

    public fun updateToken(token: String?) { state.update { Session(token, it.generation + 1) } }

    public suspend fun <T> execute(call: suspend () -> HttpResult<T>): HttpResult<T> {
        val before = state.value
        val first = call()
        if (before.value == null || currentCoroutineContext()[Refresh]?.owner === this || !rejected(first)) return first
        val next = gate.withLock {
            if (state.value === before) {
                val token = try { withContext(Refresh(this)) { refresh(before.value) } }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
                currentCoroutineContext().ensureActive()
                if (state.compareAndSet(before, Session(token, before.generation)) && token == null) expired()
            }
            state.value
        }
        if (next.generation != before.generation || next.value == null || state.value !== next) return first
        val result = call()
        if (rejected(result) && state.compareAndSet(next, Session(null, next.generation))) expired()
        return result
    }
}
