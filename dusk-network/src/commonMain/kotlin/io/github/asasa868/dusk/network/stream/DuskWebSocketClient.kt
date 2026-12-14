/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:44"
 * @version 0.1.0-alpha01
 * @description 双向连接仅允许一次收集，收集取消会关闭底层会话。
 */
package io.github.asasa868.dusk.network.stream

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.network.http.*
import io.ktor.client.*
import io.ktor.client.plugins.websocket.*
import io.ktor.client.request.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

public sealed interface SocketEvent {
    public data object Open : SocketEvent
    public data class Text(val value: String) : SocketEvent
    public class Binary(public val bytes: ByteArray) : SocketEvent
    public data class Closed(val code: Short?) : SocketEvent
    public data class Failed(val reason: String) : SocketEvent
}

/** 借用已配置双向连接插件的客户端。 */
public class DuskWebSocketClient(private val client: HttpClient) : DuskResource {
    private val active = MutableStateFlow<DefaultClientWebSocketSession?>(null)
    private val running = MutableStateFlow(false)

    public fun connect(req: Request): Flow<SocketEvent> = flow {
        check(running.compareAndSet(false, true))
        try {
            if (browserSocket() && !req.headers.isEmpty()) {
                emit(SocketEvent.Failed("socket_headers_unsupported"))
                return@flow
            }
            val session = client.webSocketSession { url(req.path); applyRequest(req) }
            active.value = session
            try {
                emit(SocketEvent.Open)
                for (frame in session.incoming) when (frame) {
                    is Frame.Text -> emit(SocketEvent.Text(frame.readText()))
                    is Frame.Binary -> emit(SocketEvent.Binary(frame.readBytes()))
                    else -> Unit
                }
                emit(SocketEvent.Closed(session.closeReason.await()?.code))
            } finally {
                active.value = null
                session.cancel()
            }
        } finally { running.value = false }
    }.catch { error ->
        if (error is CancellationException) throw error
        emit(SocketEvent.Failed("socket_failure"))
    }

    public suspend fun send(frame: Frame): Outcome<Unit> {
        if (browserSocket() && frame !is Frame.Text && frame !is Frame.Binary)
            return Outcome.Unsupported("socket", "socket_control_unsupported")
        return try {
            checkNotNull(active.value).send(frame)
            Outcome.Value(Unit)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Outcome.Failure(DuskFailure("发送失败", "socket_send_failed"))
        }
    }

    override suspend fun close() { active.value?.close(CloseReason(CloseReason.Codes.NORMAL, "")) }
}

internal expect fun browserSocket(): Boolean
