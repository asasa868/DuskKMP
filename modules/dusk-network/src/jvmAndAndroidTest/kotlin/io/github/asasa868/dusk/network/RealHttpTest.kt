package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.core.DuskLifecycleException
import io.github.asasa868.dusk.core.FailureCategory
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@Serializable
private data class FixtureMetrics(val connections: Int, val active: Int, val completed: Int, val cancelled: Int)

/** 同一服务分别经过桌面与安卓默认真实引擎，不借用模拟引擎宣称可用。 */
class RealHttpTest {
    private val base = "http://127.0.0.1:18891"

    @Test
    fun realEngineCompletesOneHundredRequestsThenReleasesConnectionsAndJobs() = runBlocking<Unit> {
        val monitor = createPlatformHttpClient()
        suspend fun metrics(): FixtureMetrics = Json.decodeFromString(monitor.get(base + "/metrics").bodyAsText())
        val before = metrics()
        var owned: HttpClient? = null
        val runtime = Dusk.create {
            install(Network, NetworkConfiguration(base, allowInsecureHttp = true, clientFactory = { configure ->
                createPlatformHttpClient(configure).also { owned = it }
            }))
        }
        val network = runtime.service(Network.key)
        try {
            repeat(100) { index ->
                assertEquals(TestProfile("demo", "林远"), network.get("/v1/profiles/demo", TestProfile.serializer(), "hundred-" + index))
            }
            assertEquals(0, network.activeRequests)
            runtime.close()
            assertTrue(owned!!.coroutineContext[Job]!!.isCompleted)
            assertTrue(owned!!.engine.coroutineContext[Job]!!.isCompleted)
            withTimeout(5_000) {
                while (metrics().let { it.active != before.active || it.connections > before.connections }) delay(20)
            }
            assertFailsWith<DuskLifecycleException> { network.get("/v1/profiles/demo", TestProfile.serializer()) }
        } finally { runtime.close(); monitor.close() }
    }

    @Test
    fun realHttpRefusalTimeoutInvalidJsonAndMissingFieldsKeepCorrectCategories() = runBlocking<Unit> {
        val runtime = Dusk.create { install(Network, NetworkConfiguration(base, allowInsecureHttp = true, requestTimeoutMillis = 250)) }
        try {
            for ((scenario, expected) in listOf("failure" to FailureCategory.HTTP, "malformed" to FailureCategory.DECODING,
                "missing" to FailureCategory.DECODING, "slow" to FailureCategory.TIMEOUT)) {
                assertEquals(expected, assertFailsWith<NetworkException> {
                    runtime.service(Network.key).get("/v1/profiles/demo?scenario=" + scenario, TestProfile.serializer())
                }.failure.category)
            }
        } finally { runtime.close() }
        val refused = Dusk.create { install(Network, NetworkConfiguration("http://127.0.0.1:18893", allowInsecureHttp = true)) }
        try {
            assertEquals(FailureCategory.TRANSPORT, assertFailsWith<NetworkException> {
                refused.service(Network.key).get("/v1/profiles/demo", TestProfile.serializer())
            }.failure.category)
        } finally { refused.close() }
    }

    @Test
    fun realSlowCancellationClosesCallAndBorrowedHostRemainsUsable() = runBlocking<Unit> {
        val host = createPlatformHttpClient()
        val runtime = Dusk.create { install(Network, NetworkConfiguration(base, client = host, allowInsecureHttp = true)) }
        val network = runtime.service(Network.key)
        try {
            val pending = async(Dispatchers.Default) { network.get("/v1/profiles/demo?scenario=slow", TestProfile.serializer()) }
            withTimeout(5_000) { while (network.activeRequests == 0) delay(10) }
            delay(100)
            pending.cancelAndJoin()
            assertFailsWith<CancellationException> { pending.await() }
            assertEquals(0, network.activeRequests)
            runtime.close()
            assertTrue(host.coroutineContext[Job]!!.isActive)
            assertEquals(200, host.get(base + "/v1/profiles/demo").status.value)
        } finally { runtime.close(); host.close() }
    }
}
