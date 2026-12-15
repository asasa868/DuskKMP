/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:44"
 * @version 0.1.0-alpha01
 * @description 以真实请求并发验证组合服务、流、关闭和取消。
 */
package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.network.http.*
import io.github.asasa868.dusk.network.stream.*
import io.ktor.client.plugins.sse.*
import io.ktor.client.plugins.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*
import kotlin.test.*

class StreamTest {
    private val base = "http://127.0.0.1:18891"

    @Test fun concurrentHundred() = runNetworkTest {
        val seen = MutableStateFlow(0)
        val builder = NetworkBuilder(NetworkConfiguration(base, allowInsecureHttp = true))
        builder.observerFactory = { NetworkObserver { _, status -> if (status == 200) seen.update { it + 1 } } }
        val runtime = Dusk.create { install(Network, builder.build()) }
        val api = runtime.service(Network.key)
        try {
            val jobs = List(100) { async { api.execute(Request("fixture/flags"), JsonElement.serializer()) } }
            jobs.awaitAll().forEach { assertEquals(HttpResult.Success(Json.parseToJsonElement("""{"demo":"true"}""")), it) }
            assertEquals(100, seen.value)
            assertEquals(0, api.activeRequests)
        } finally { runtime.close() }
    }

    @Test fun multilineAndCancel() = runNetworkTest {
        val client = createPlatformHttpClient { install(SSE) }
        try {
            val source = DuskSseClient(client)
            val events = source.events(Request("$base/fixture/events")).toList()
            assertEquals(SseEvent("one\ntwo", "7", "item", 1500), events.first())
            assertEquals("end", events.last().data)
            withTimeout(3000) { assertEquals(events.first(), source.events(Request("$base/fixture/events?hold=1")).first()) }
        } finally { client.close() }
    }

    @Test fun echoAndClose() = runNetworkTest {
        val client = createPlatformHttpClient { install(WebSockets) }
        val socket = DuskWebSocketClient(client)
        val events = mutableListOf<SocketEvent>()
        try {
            withTimeout(5000) {
                socket.connect(Request("ws://127.0.0.1:18892/fixture/ws")).collect {
                    events += it
                    when (it) {
                        SocketEvent.Open -> assertIs<Outcome.Value<Unit>>(socket.send(Frame.Text("hello")))
                        is SocketEvent.Text -> assertIs<Outcome.Value<Unit>>(socket.send(Frame.Binary(true, byteArrayOf(1, 2))))
                        is SocketEvent.Binary -> socket.close()
                        else -> Unit
                    }
                }
            }
            assertEquals(4, events.size, events.toString())
            assertEquals(SocketEvent.Text("hello"), events[1])
            assertContentEquals(byteArrayOf(1, 2), (events[2] as SocketEvent.Binary).bytes)
            assertIs<SocketEvent.Closed>(events.last())
        } finally { client.close() }
    }
}
