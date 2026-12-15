/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 内存快照先提交，串行写入只读取最新版本，清除后不重放旧快照。
 */
package io.github.asasa868.dusk.session.cookie

import io.github.asasa868.dusk.core.*
import io.ktor.http.*
import io.ktor.util.date.GMTDate
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock

@Serializable
internal data class Entry(
    val name: String, val value: String, val domain: String, val hostOnly: Boolean,
    val path: String, val secure: Boolean, val httpOnly: Boolean, val expires: Long?, val encoding: CookieEncoding,
) {
    fun matches(url: Url): Boolean {
        val host = url.host.lowercase()
        val target = url.encodedPath.ifEmpty { "/" }
        return (host == domain || !hostOnly && host.endsWith(".$domain")) &&
            (!secure || url.protocol == URLProtocol.HTTPS) &&
            (target == path || target.startsWith(if (path.endsWith('/')) path else "$path/"))
    }
    fun cookie() = Cookie(name, value, encoding, expires = expires?.let { GMTDate(it) },
        domain = domain.takeUnless { hostOnly }, path = path, secure = secure, httpOnly = httpOnly)
}

private fun address(text: String): Url {
    require(text.startsWith("https://", true) || text.startsWith("http://", true))
    return Url(text).also { require(it.host.isNotBlank() && it.user == null && it.password == null) }
}

private fun Cookie.entry(url: Url, now: Long): Entry? {
    val host = url.host.lowercase()
    val scope = domain?.lowercase()?.removePrefix(".") ?: host
    if (domain != null && (host != scope && !host.endsWith(".$scope") || !allowedDomain(scope))) return null
    if (secure && url.protocol != URLProtocol.HTTPS || name.startsWith("__Secure-") && !secure) return null
    if (name.startsWith("__Host-") && (!secure || domain != null || path != "/")) return null
    if (name.isBlank() || name.any { it <= ' ' || it in "=;," } || value.any { it.code < 32 || it == ';' }) return null
    val route = path?.takeIf { it.startsWith('/') } ?: url.encodedPath.substringBeforeLast('/', "").ifEmpty { "/" }
    val expiry = maxAge?.let { if (it <= 0) now else now + it * 1000L } ?: expires?.timestamp
    return Entry(name, value, scope, domain == null, route, secure, httpOnly, expiry, encoding)
}

private data class Snapshot(val items: List<Entry> = emptyList(), val revision: Long = 0, val closed: Boolean = false)
internal class PersistentSession(
    private val disk: KeyValueStore, private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : SessionStore {
    private val state = MutableStateFlow(Snapshot())
    private val gate = Mutex()
    private var written = 0L
    private val pending = Channel<Unit>(Channel.CONFLATED)
    private val writer = CoroutineScope(Dispatchers.Default).launch {
        for (signal in pending) gate.withLock { if (!closed) persist() }
    }
    val closed get() = state.value.closed

    private fun change(transform: (List<Entry>) -> List<Entry>): List<Entry> {
        val time = now()
        val next = state.updateAndGet { old ->
            check(!old.closed)
            val items = transform(old.items).filter { it.expires == null || it.expires > time }
            if (old.items == items) old else Snapshot(items, old.revision + 1)
        }
        pending.trySend(Unit)
        return next.items
    }
    override fun loadForRequest(url: String): List<Cookie> {
        val target = address(url)
        return change { it }.filter { it.matches(target) }.sortedByDescending { it.path.length }.map { it.cookie() }
    }
    override fun saveFromResponse(url: String, cookies: List<Cookie>) {
        val target = address(url)
        val incoming = cookies.mapNotNull { it.entry(target, now()) }
        change { previous ->
            val entries = previous.toMutableList()
            for (item in incoming) {
                if (target.protocol != URLProtocol.HTTPS && entries.any { it.name == item.name && it.secure && it.domain == item.domain }) continue
                entries.removeAll { it.name == item.name && it.domain == item.domain && it.path == item.path }
                entries.add(item)
            }
            entries
        }
    }
    private suspend fun attempt(code: String, block: suspend () -> Unit): Outcome<Unit> = try {
        block()
        Outcome.Value(Unit)
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        Outcome.Failure(DuskFailure("会话存储失败", code))
    }
    private suspend fun persist() = attempt("session_write_failed") {
        val current = state.value
        if (written != current.revision) {
            if (current.items.isEmpty()) disk.remove("cookies")
            else disk.put("cookies", Json.encodeToString(current.items))
            written = current.revision
        }
    }
    override suspend fun hydrate(): Outcome<Unit> = gate.withLock {
        val before = state.value
        check(!before.closed)
        if (before.revision != written) return@withLock persist()
        attempt("session_read_failed") {
            val saved = disk.get("cookies")?.let { Json.decodeFromString<List<Entry>>(it) }.orEmpty()
            val time = now()
            val active = saved.filter { it.expires == null || it.expires > time }
            val next = Snapshot(active, written + if (active.size == saved.size) 0 else 1)
            if (state.compareAndSet(before, next) && next.revision != written) pending.trySend(Unit)
        }
    }
    override suspend fun flush(): Outcome<Unit> = gate.withLock { check(!closed); persist() }
    override suspend fun clear(domain: String?): Outcome<Unit> {
        val scope = domain?.lowercase()?.removePrefix(".")
        require(scope == null || scope.isNotBlank())
        change { entries -> if (scope == null) emptyList() else entries.filterNot { it.domain == scope || it.domain.endsWith(".$scope") } }
        return flush()
    }
    override suspend fun close(): Unit = withContext(NonCancellable) {
        gate.withLock {
            if (closed) return@withLock
            state.update { it.copy(closed = true) }
            pending.close()
            try { check(persist() is Outcome.Value) { "会话关闭时写入失败" } }
            finally { disk.close() }
        }
        writer.join()
    }
}
