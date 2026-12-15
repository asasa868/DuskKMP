@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.core.DuskLifecycleException
import io.github.asasa868.dusk.core.FailureCategory
import io.ktor.client.request.header
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private fun browserOrigin(): String = js("window.location.origin")

/** 真实浏览器的同源、允许跨源和预检拒绝；直接使用默认浏览器引擎。 */
class BrowserHttpTest {
    @Test
    fun browserHttpTimeoutMalformedAndMissingFieldsHaveStableCategories() = runNetworkTest {
        val runtime = Dusk.create { install(Network, NetworkConfiguration(browserOrigin(), allowInsecureHttp = true, requestTimeoutMillis = 250)) }
        try {
            for ((scenario, expected) in listOf("failure" to FailureCategory.HTTP, "slow" to FailureCategory.TIMEOUT,
                "malformed" to FailureCategory.DECODING, "missing" to FailureCategory.DECODING)) {
                assertEquals(expected, assertFailsWith<NetworkException> {
                    runtime.service(Network.key).get("/v1/profiles/demo?scenario=" + scenario, TestProfile.serializer())
                }.failure.category)
            }
        } finally { runtime.close() }
    }

    @Test
    fun browserCancellationAndRuntimeClosePreserveBorrowedHostClient() = runNetworkTest {
        val host = createPlatformHttpClient()
        val base = "http://127.0.0.1:18892"
        suspend fun serverOutcome(): String = Json.parseToJsonElement(
            host.get(base + "/metrics?requestId=browser-cancel-real").bodyAsText(),
        ).jsonObject.getValue("outcome").jsonPrimitive.content
        val runtime = Dusk.create { install(Network, NetworkConfiguration(base, allowInsecureHttp = true, client = host)) }
        val network = runtime.service(Network.key)
        try {
            val pending = async { network.get("/v1/profiles/demo?scenario=slow", TestProfile.serializer(), "browser-cancel-real") }
            withTimeout(5_000) { while (serverOutcome() != "active") delay(10) }
            pending.cancelAndJoin()
            assertFailsWith<CancellationException> { pending.await() }
            assertEquals(0, network.activeRequests)
            withTimeout(5_000) { while (serverOutcome() != "cancelled") delay(10) }
            runtime.close()
            assertTrue(host.coroutineContext[Job]!!.isActive)
            assertEquals(200, host.get(base + "/v1/profiles/demo").status.value)
            assertFailsWith<DuskLifecycleException> { network.get("/v1/profiles/demo", TestProfile.serializer()) }
        } finally { runtime.close(); host.close() }
    }

    @Test
    fun browserOneHundredRequestsLeaveNoCallsOrClientJobsAfterClose() = runNetworkTest {
        var captured: HttpClient? = null
        val runtime = Dusk.create {
            install(Network, NetworkConfiguration(browserOrigin(), allowInsecureHttp = true, clientFactory = { configure ->
                createPlatformHttpClient(configure).also { captured = it }
            }))
        }
        val network = runtime.service(Network.key)
        var completedRequests = 0
        try {
            repeat(100) { index ->
                try {
                    assertEquals("demo", network.get("/v1/profiles/demo", TestProfile.serializer(), "browser-hundred-" + index).id)
                    completedRequests++
                } catch (error: Throwable) {
                    println("BROWSER_HTTP_100_REQUEST_FAILURE index=" + index + " completed=" + completedRequests +
                        " activeRequests=" + network.activeRequests + " error=" + error.stackTraceToString())
                    throw error
                }
            }
            assertEquals(0, network.activeRequests,
                "百次成功响应后仍有在途登记：completedRequests=" + completedRequests + " activeRequests=" + network.activeRequests)
        } finally {
            try {
                runtime.close()
            } catch (error: Throwable) {
                println("BROWSER_HTTP_100_CLOSE_FAILURE completed=" + completedRequests +
                    " activeRequests=" + network.activeRequests +
                    " clientJobCompleted=" + captured?.coroutineContext?.get(Job)?.isCompleted +
                    " engineJobCompleted=" + captured?.engine?.coroutineContext?.get(Job)?.isCompleted +
                    " error=" + error.stackTraceToString())
                throw error
            }
        }
        val clientJob = captured!!.coroutineContext[Job]!!
        val engineJob = captured!!.engine.coroutineContext[Job]!!
        println("BROWSER_HTTP_100_CLOSE_STATE completed=" + completedRequests +
            " activeRequests=" + network.activeRequests + " clientJobCompleted=" + clientJob.isCompleted +
            " engineJobCompleted=" + engineJob.isCompleted)
        assertEquals(0, network.activeRequests, "关闭返回后仍有已登记请求")
        assertTrue(clientJob.isCompleted, "关闭返回后自建客户端任务尚未完成")
        assertTrue(engineJob.isCompleted, "关闭返回后自建引擎任务尚未完成")
        assertFailsWith<DuskLifecycleException> { network.get("/v1/profiles/demo", TestProfile.serializer()) }
    }

    @Test
    fun browserSameOriginRequestUsesFixtureProxy() = runNetworkTest {
        val runtime = Dusk.create { install(Network, NetworkConfiguration(browserOrigin(), allowInsecureHttp = true)) }
        try {
            try {
                assertEquals("demo", runtime.service(Network.key).get("/v1/profiles/demo", TestProfile.serializer(), "browser-same").id)
            } catch (error: NetworkException) {
                println("BROWSER_ENGINE_DIAGNOSTIC " + error.cause?.stackTraceToString())
                throw error
            }
        } finally { runtime.close() }
    }

    @Test
    fun browserAllowedCorsWithPreflightCompletes() = runNetworkTest {
        val runtime = Dusk.create { install(Network, NetworkConfiguration("http://127.0.0.1:18892", allowInsecureHttp = true)) }
        try {
            assertEquals("林远", runtime.service(Network.key).get("/v1/profiles/demo", TestProfile.serializer(), "browser-cors") {
                header("X-Fixture-Preflight", "allowed")
            }.displayName)
        } finally { runtime.close() }
    }

    @Test
    fun browserRejectedPreflightBecomesTransportFailure() = runNetworkTest {
        val runtime = Dusk.create { install(Network, NetworkConfiguration("http://127.0.0.1:18892", allowInsecureHttp = true)) }
        try {
            val error = assertFailsWith<NetworkException> {
                runtime.service(Network.key).get("/v1/profiles/demo?cors=deny", TestProfile.serializer(), "browser-denied") {
                    header("X-Fixture-Preflight", "denied")
                }
            }
            assertEquals(FailureCategory.TRANSPORT, error.failure.category)
        } finally { runtime.close() }
    }

    @Test
    fun browserRejectedSimpleCrossOriginResponseBecomesTransportFailure() = runNetworkTest {
        val runtime = Dusk.create { install(Network, NetworkConfiguration("http://127.0.0.1:18892", allowInsecureHttp = true)) }
        try {
            val error = assertFailsWith<NetworkException> {
                runtime.service(Network.key).get("/v1/profiles/demo?cors=deny", TestProfile.serializer())
            }
            assertEquals(FailureCategory.TRANSPORT, error.failure.category)
        } finally { runtime.close() }
    }
}
