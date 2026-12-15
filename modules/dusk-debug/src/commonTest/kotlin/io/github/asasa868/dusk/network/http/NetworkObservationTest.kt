/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:07"
 * @version 0.1.0-alpha01
 * @description 通过客户端发送链路验证观察时序、分类、预览字节边界与入缓冲前的脱敏。
 */
package io.github.asasa868.dusk.network.http

import io.github.asasa868.dusk.debug.network.RecordBuffer
import io.github.asasa868.dusk.debug.network.Redaction
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private fun runObservationTest(block: suspend () -> Unit) = runTest {
    withContext(Dispatchers.Default) { block() }
}

class NetworkObservationTest {
    private val origin = "https://fixture.test"
    private val hooks = DuskNetworkDebugHooks()
    private val buffer = RecordBuffer()
    private var active = true
    private val observer = DuskNetworkDebugInterceptor(buffer, 6, { active }, { 7L })
    private val networkConfig = NetworkBuilder(origin).apply { observerFactory = hooks.observerFactory }.build()

    private fun client(): HttpClient = HttpClient(MockEngine) {
        networkConfig.configureClient!!.invoke(this)
        engine {
            addHandler { request ->
                val path = request.url.encodedPath
                if (path == "/fail") error("transport-private")
                val payload = if (path == "/large" || path == "/known") "中文!" else "中文"
                val headers = Headers.build {
                    append("content-type", when (path) {
                        "/stream" -> "Text/Event-Stream; charset=utf-8"
                        "/binary" -> "application/octet-stream"
                        else -> "text/plain; charset=utf-8"
                    })
                    if (path == "/compressed") append("content-encoding", "GZip")
                    if (path == "/known") append("content-length", "7")
                    append("location", "https://fixture.test/?code=redirect-private")
                }
                respond(payload.encodeToByteArray(), headers = headers)
            }
        }
    }

    @Test fun receivesExactlyOnceWithoutConsumingBusinessBody() = runObservationTest {
        assertTrue(hooks.bind(observer))
        val client = client()
        try {
            val original = client.get("$origin/ok?key=query-private") { header("X-Custom", "header-private") }
            assertEquals("中文", original.bodyAsText())
            assertEquals("中文", buffer.snapshot().single().preview)
            assertEquals(6L, buffer.snapshot().single().responseBytes)
            for (path in listOf("large", "known", "stream", "compressed", "binary")) {
                client.get("$origin/$path")
            }
            client.prepareGet("$origin/streaming-text").execute { response ->
                assertEquals("中文", response.bodyAsText())
            }
            val records = buffer.snapshot()
            assertEquals(listOf("text", "over_limit", "over_limit", "event_stream", "compressed", "binary", "omitted"),
                records.map { it.bodyKind })
            assertTrue(records.drop(1).all { it.preview == null })
            assertFalse(records.toString().contains("-private"))
        } finally {
            client.close()
        }
    }

    @Test fun pausedRequestsAreIgnoredAndFailuresNeverKeepMessages() = runObservationTest {
        assertTrue(hooks.bind(observer))
        val client = client()
        try {
            active = false
            client.get("$origin/paused")
            assertTrue(buffer.snapshot().isEmpty())
            active = true
            assertFailsWith<IllegalStateException> { client.get("$origin/fail?x=query-private") }
            val failure = buffer.snapshot().single()
            assertEquals("network_error", failure.error)
            assertEquals(0, failure.status)
            assertFalse(failure.toString().contains("-private"))
        } finally {
            client.close()
        }
    }

    @Test fun lateBindingDoesNotAttachToExistingOrSubsequentClients() = runObservationTest {
        val first = client()
        try {
            assertFalse(hooks.bind(observer))
            assertTrue(hooks.lateInstall)
            assertSame(NetworkObserver.None, hooks.observerFactory())
            first.get("$origin/first")
            val second = client()
            try {
                second.get("$origin/second")
            } finally {
                second.close()
            }
            assertTrue(buffer.snapshot().isEmpty())
        } finally {
            first.close()
        }
    }

    @Test fun closingDuringRedactionPreventsLateWrites() {
        val closing = DuskNetworkDebugInterceptor(buffer, 8, { active }, {
            active = false
            1L
        })
        closing.response(NetworkRequestInfo("GET", origin), NetworkResponseInfo(
            status = 200, bodyKind = NetworkBodyKind.TEXT, bodyPreview = "ok",
        ))
        assertTrue(buffer.snapshot().isEmpty())
    }

    @Test fun structuredSecretsAreMaskedAndInvalidJsonIsOmitted() {
        val body = """{"users":[{"access_token":"a\"b","phone":123,"api-key":{"id":1},"name":"林"}]}"""
        assertEquals("""{"users":[{"access_token":"***","phone":"***","api-key":"***","name":"林"}]}""",
            Redaction.text(body))
        assertNull(Redaction.text("{\"token\":\"broken"))
        assertEquals("a=***&b=***", Redaction.text("a=one&b=two", "application/x-www-form-urlencoded"))
        assertEquals("https://fixture.test/path?x=***&***", Redaction.url("https://a:b@c@fixture.test/path?x=y&z#f"))
        assertEquals("中", Redaction.truncate("中文", 5))
        val short = DuskNetworkDebugInterceptor(buffer, 11, { true }, { 1L })
        short.response(NetworkRequestInfo("GET", origin), NetworkResponseInfo(
            status = 200, bodyKind = NetworkBodyKind.TEXT, bodyPreview = """{"token":1}""",
        ))
        assertEquals("over_limit", buffer.snapshot().single().bodyKind)
        assertNull(buffer.snapshot().single().preview)
    }
}
