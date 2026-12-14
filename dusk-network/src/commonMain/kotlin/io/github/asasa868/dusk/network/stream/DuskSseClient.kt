/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:44"
 * @version 0.1.0-alpha01
 * @description 通过平台引擎流式读取事件，收集结束即归还连接。
 */
package io.github.asasa868.dusk.network.stream

import io.github.asasa868.dusk.network.http.*
import io.ktor.client.HttpClient
import io.ktor.client.plugins.sse.*
import io.ktor.client.request.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.cancel

public data class SseEvent(val data: String, val id: String?, val event: String?, val retry: Long?)

/** 借用安装了事件流插件的客户端，默认不自动重连。 */
public class DuskSseClient(private val client: HttpClient) {
    public fun events(req: Request): Flow<SseEvent> = flow {
        checkStreaming()
        client.sse(request = { url(req.path); applyRequest(req) }, showRetryEvents = true) {
            try {
                incoming.collect { event ->
                    event.data?.let { emit(SseEvent(it.replace("\r\n", "\n"), event.id, event.event, event.retry)) }
                }
            } finally { cancel() }
        }
    }
}

internal expect fun checkStreaming()
