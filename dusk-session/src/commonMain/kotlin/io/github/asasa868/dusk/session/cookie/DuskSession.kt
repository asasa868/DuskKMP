/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 按宿主选择具名加密仓或浏览器托管的会话。
 */
package io.github.asasa868.dusk.session.cookie

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.storage.crypto.*
import io.ktor.http.Cookie
import kotlinx.coroutines.sync.*

/** 托管会话只能请求服务端登出。 */
public interface ManagedSession {
    /** 服务端确认后返回成功，域名为空表示清空当前仓。 */
    public suspend fun clear(domain: String? = null): Outcome<Unit>
    /** 返回写入结果，托管端返回平台不支持。 */
    public suspend fun flush(): Outcome<Unit>
}

/** 按实际请求地址读写应用自己的会话。 */
public interface CookieSession {
    /** 返回仍有效且符合地址限制的副本。 */
    public fun loadForRequest(url: String): List<Cookie>
    /** 只接收响应来源有权设置的条目。 */
    public fun saveFromResponse(url: String, cookies: List<Cookie>)
}

/** 关闭前刷新最后一次内存修改，借用的存储运行时仍由宿主管理。 */
public interface SessionStore : ManagedSession, CookieSession, DuskResource {
    /** 恢复已认证快照，读取失败时保留内存。 */
    public suspend fun hydrate(): Outcome<Unit>
}

/** 原生宿主注入加密仓和密钥提供者，网页只需指定同源登出路径。 */
public class DuskSession(
    private val stores: SecureStores? = null,
    private val keys: KeyProvider? = null,
    private val logoutPath: String = "/session/logout",
) : DuskResource {
    private val gate = Mutex()
    private val sessions = mutableMapOf<String, PersistentSession>()
    private var closed = false

    /** 同一宿主的同名会话共用一个写入队列，首次打开先校验密文。 */
    public suspend fun encrypted(name: String): Outcome<SessionStore> = gate.withLock {
        check(!closed)
        if (browserManaged) return@withLock Outcome.Unsupported("session.encrypted", "浏览器不开放应用会话仓")
        require(name.matches(Regex("[a-z0-9][a-z0-9_-]{0,67}")))
        sessions[name]?.takeUnless { it.closed }?.let { return@withLock Outcome.Value(it) }
        if (stores == null || keys == null) return@withLock Outcome.Failure(DuskFailure("缺少安全后端", "secure_store_unavailable"))
        when (val opened = stores.open("session_" + name, keys)) {
            is Outcome.Failure -> opened
            is Outcome.Unsupported -> opened
            is Outcome.Value -> {
                val session = PersistentSession(opened.value)
                try {
                    when (val restored = session.hydrate()) {
                        is Outcome.Failure -> restored
                        is Outcome.Unsupported -> restored
                        is Outcome.Value -> Outcome.Value(session.also { sessions[name] = it })
                    }
                } finally {
                    if (sessions[name] !== session) session.close()
                }
            }
        }
    }

    /** 网页只接受同源绝对路径，避免把登出请求交给第三方。 */
    public fun managedSession(): Outcome<ManagedSession> {
        require(logoutPath.startsWith('/') && !logoutPath.startsWith("//") && '\\' !in logoutPath && logoutPath.none { it <= ' ' })
        return managed(logoutPath)
    }

    override suspend fun close(): Unit = gate.withLock {
        closed = true
        val errors = sessions.values.mapNotNull { runCatching { it.close() }.exceptionOrNull() }
        sessions.clear()
        errors.firstOrNull()?.let { throw it }
    }
}

internal expect val browserManaged: Boolean
internal expect fun managed(path: String): Outcome<ManagedSession>
internal expect fun allowedDomain(domain: String): Boolean
