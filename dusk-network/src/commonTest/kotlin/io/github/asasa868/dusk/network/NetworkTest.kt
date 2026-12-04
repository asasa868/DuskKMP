package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.core.Dusk
import io.github.asasa868.dusk.core.DuskCloseException
import io.github.asasa868.dusk.core.DuskEnvironment
import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.DuskInitializationException
import io.github.asasa868.dusk.core.DuskLifecycleException
import io.github.asasa868.dusk.core.FailureCategory
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@Serializable
internal data class TestProfile(val id: String, val displayName: String)

@Serializable
private data class Envelope(val code: Int, val msg: String, val data: TestProfile)

@Serializable
private data class NestedEnvelope(val result: Envelope)

private fun factory(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): HttpClientFactory =
    { configure -> HttpClient(MockEngine) { configure(); engine { addHandler(handler) } } }

/** 公共契约的确定性测试；真实引擎与跨源行为另由平台测试验证。 */
class NetworkTest {
    @Test
    fun nativeClientConfigurationIsAppliedWithoutReplacingFrameworkSettings() = runNetworkTest {
        val runtime = Dusk.create {
            install(Network, NetworkConfiguration("https://fixture.invalid", configureClient = {
                defaultRequest { header("X-Configured", "native-client") }
            }, clientFactory = factory { request ->
                assertEquals("native-client", request.headers["X-Configured"])
                respond("""{"id":"demo","displayName":"林远"}""")
            }))
        }
        try { assertEquals("demo", runtime.service(Network.key).get("/", TestProfile.serializer()).id) }
        finally { runtime.close() }
    }

    @Test
    fun plainDtoAndNativeRequestConfigurationKeepCorrelation() = runNetworkTest {
        val runtime = Dusk.create {
            install(Network, NetworkConfiguration("https://fixture.invalid", clientFactory = factory { request ->
                assertEquals("request-7", request.headers["X-Request-ID"])
                assertEquals("native", request.headers["X-Extension"])
                assertEquals("/v1/profiles/demo", request.url.encodedPath)
                respond("""{"id":"demo","displayName":"林远"}""")
            }))
        }
        try {
            assertEquals(TestProfile("demo", "林远"), runtime.service(Network.key).get(
                "/v1/profiles/demo", TestProfile.serializer(), "request-7",
            ) { header("X-Extension", "native") })
            assertEquals(0, runtime.service(Network.key).activeRequests)
        } finally { runtime.close() }
    }

    @Test
    fun httpErrorsNeverDecodeOrExposeBody() = runNetworkTest {
        val runtime = Dusk.create {
            install(Network, NetworkConfiguration("https://fixture.invalid", clientFactory = factory {
                respond("secret-response-body", HttpStatusCode.InternalServerError)
            }))
        }
        try {
            val error = assertFailsWith<NetworkException> {
                runtime.service(Network.key).get("/v1/profiles/demo", TestProfile.serializer(), "http-1")
            }
            assertEquals(FailureCategory.HTTP, error.failure.category)
            assertEquals("http_500", error.failure.code)
            assertEquals("http-1", error.failure.correlationId)
            assertFalse(error.failure.toString().contains("secret-response-body"))
            val nativeValidation = assertFailsWith<NetworkException> {
                runtime.service(Network.key).get("/v1/profiles/demo", TestProfile.serializer()) { expectSuccess = true }
            }
            assertEquals(FailureCategory.HTTP, nativeValidation.failure.category)
            assertFalse(nativeValidation.failure.toString().contains("secret-response-body"))
        } finally { runtime.close() }
    }

    @Test
    fun malformedAndMissingRequiredFieldsAreDecodingFailures() = runNetworkTest {
        for (body in listOf("{broken", """{"id":"demo"}""")) {
            val runtime = Dusk.create {
                install(Network, NetworkConfiguration("https://fixture.invalid", clientFactory = factory { respond(body) }))
            }
            try {
                val error = assertFailsWith<NetworkException> { runtime.service(Network.key).get("/", TestProfile.serializer()) }
                assertEquals(FailureCategory.DECODING, error.failure.category)
            } finally { runtime.close() }
        }
    }

    @Test
    fun unknownFieldPolicyIsCallerConfigured() = runNetworkTest {
        for (lenient in listOf(false, true)) {
            val runtime = Dusk.create {
                install(Network, NetworkConfiguration("https://fixture.invalid", json = Json { ignoreUnknownKeys = lenient },
                    clientFactory = factory { respond("""{"id":"demo","displayName":"林远","extra":1}""") }))
            }
            try {
                if (lenient) assertEquals("demo", runtime.service(Network.key).get("/", TestProfile.serializer()).id)
                else assertEquals(FailureCategory.DECODING, assertFailsWith<NetworkException> {
                    runtime.service(Network.key).get("/", TestProfile.serializer())
                }.failure.category)
            } finally { runtime.close() }
        }
    }

    @Test
    fun envelopesArePreservedAndBusinessSuccessRulesAreExplicit() = runNetworkTest {
        val body = """{"code":37,"msg":"拒绝","data":{"id":"demo","displayName":"林远"}}"""
        val runtime = Dusk.create {
            install(Network, NetworkConfiguration("https://fixture.invalid", clientFactory = factory { respond(body) }))
        }
        try {
            val network = runtime.service(Network.key)
            assertEquals(37, network.get("/", Envelope.serializer()).code)
            val error = assertFailsWith<NetworkException> {
                network.getAdapted("/", Envelope.serializer()) { envelope ->
                    if (envelope.code != 101) throw NetworkException(DuskFailure("业务拒绝", "profile_rejected", FailureCategory.BUSINESS))
                    envelope.data
                }
            }
            assertEquals(FailureCategory.BUSINESS, error.failure.category)
            assertEquals("profile_rejected", error.failure.code)
            assertEquals(FailureCategory.DECODING, assertFailsWith<NetworkException> {
                network.get("/", TestProfile.serializer())
            }.failure.category)
        } finally { runtime.close() }
    }

    @Test
    fun nestedEnvelopeCanBeAdaptedWithoutFrameworkFieldKnowledge() = runNetworkTest {
        val runtime = Dusk.create {
            install(Network, NetworkConfiguration("https://fixture.invalid", clientFactory = factory {
                respond("""{"result":{"code":101,"msg":"成功","data":{"id":"demo","displayName":"林远"}}}""")
            }))
        }
        try {
            assertEquals("林远", runtime.service(Network.key).getAdapted("/", NestedEnvelope.serializer()) { it.result.data }.displayName)
        } finally { runtime.close() }
    }

    @Test
    fun adapterCancellationIsNeverConvertedToBusinessFailure() = runNetworkTest {
        val runtime = Dusk.create {
            install(Network, NetworkConfiguration("https://fixture.invalid", clientFactory = factory {
                respond("""{"id":"demo","displayName":"林远"}""")
            }))
        }
        try {
            assertFailsWith<CancellationException> {
                runtime.service(Network.key).getAdapted("/", TestProfile.serializer()) { throw CancellationException("取消") }
            }
        } finally { runtime.close() }
    }

    @Test
    fun userCancellationReachesUnderlyingCallAndClearsRegistration() = runNetworkTest {
        val entered = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val runtime = Dusk.create {
            install(Network, NetworkConfiguration("https://fixture.invalid", clientFactory = factory {
                entered.complete(Unit)
                try { awaitCancellation() } finally { stopped.complete(Unit) }
            }))
        }
        try {
            val network = runtime.service(Network.key)
            val request = async { network.get("/", TestProfile.serializer()) }
            entered.await()
            assertEquals(1, network.activeRequests)
            request.cancelAndJoin()
            stopped.await()
            assertEquals(0, network.activeRequests)
            assertTrue(request.isCancelled)
        } finally { runtime.close() }
    }

    @Test
    fun closingBorrowedClientInstanceCancelsOnlyOwnCallsAndHostStillWorks() = runNetworkTest {
        val entered = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val host = HttpClient(MockEngine) {
            engine { addHandler { request ->
                if (request.url.encodedPath == "/slow") {
                    entered.complete(Unit)
                    try { awaitCancellation() } finally { stopped.complete(Unit) }
                }
                respond("""{"id":"demo","displayName":"林远"}""")
            } }
        }
        val runtime = Dusk.create { install(Network, NetworkConfiguration("https://fixture.invalid", client = host)) }
        try {
            val network = runtime.service(Network.key)
            val pending = async { network.get("/slow", TestProfile.serializer()) }
            entered.await()
            runtime.close()
            stopped.await()
            pending.join()
            assertTrue(pending.isCancelled)
            assertEquals(0, network.activeRequests)
            assertTrue(host.coroutineContext[Job]!!.isActive)
            assertEquals(HttpStatusCode.OK, host.get("https://fixture.invalid/host").status)
            assertFailsWith<DuskLifecycleException> { network.get("/", TestProfile.serializer()) }
        } finally { runtime.close(); host.close() }
    }

    @Test
    fun oneHundredRequestsThenCloseTerminateOwnedClientAndEngine() = runNetworkTest {
        var captured: HttpClient? = null
        val runtime = Dusk.create {
            install(Network, NetworkConfiguration("https://fixture.invalid", clientFactory = { configure ->
                factory { respond("""{"id":"demo","displayName":"林远"}""") }(configure).also { captured = it }
            }))
        }
        val network = runtime.service(Network.key)
        try {
            repeat(100) { assertEquals("demo", network.get("/", TestProfile.serializer()).id) }
            assertEquals(0, network.activeRequests)
        } finally { runtime.close() }
        assertTrue(captured!!.coroutineContext[Job]!!.isCompleted)
        assertTrue(captured!!.engine.coroutineContext[Job]!!.isCompleted)
        assertFailsWith<DuskLifecycleException> { network.get("/", TestProfile.serializer()) }
        runtime.close()
    }

    @Test
    fun unsupportedPlatformAndTransportErrorsHaveDifferentCategories() = runNetworkTest {
        for ((cause, category) in listOf(
            UnsupportedOperationException("platform-secret-reason") to FailureCategory.PLATFORM_UNSUPPORTED,
            IllegalStateException("内部传输原因") to FailureCategory.TRANSPORT,
        )) {
            val runtime = Dusk.create {
                install(Network, NetworkConfiguration("https://fixture.invalid", clientFactory = factory { throw cause }))
            }
            try {
                val error = assertFailsWith<NetworkException> { runtime.service(Network.key).get("/", TestProfile.serializer()) }
                assertEquals(category, error.failure.category)
                assertFalse(error.failure.message.contains(cause.message!!))
            } finally { runtime.close() }
        }
    }

    @Test
    fun closeCancelsOwnedClientAndReleasesCallWithinDeadline() = runNetworkTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var captured: HttpClient? = null
        val runtime = Dusk.create(DuskEnvironment(closeTimeoutMillis = 200)) {
            install(Network, NetworkConfiguration("https://fixture.invalid", clientFactory = { configure ->
                factory {
                    withContext(NonCancellable) {
                        entered.complete(Unit)
                        release.await()
                    }
                    respond("""{"id":"demo","displayName":"林远"}""")
                }(configure).also { captured = it }
            }))
        }
        val network = runtime.service(Network.key)
        val clientJob = captured!!.coroutineContext[Job]!!
        val engineJob = captured!!.engine.coroutineContext[Job]!!
        val pending = async { network.get("/", TestProfile.serializer()) }
        entered.await()
        try {
            runtime.close()
            assertTrue(runtime.snapshot().failedClosures.isEmpty())
            assertEquals(0, network.activeRequests)
            assertTrue(clientJob.isCancelled)
            assertTrue(engineJob.isCompleted)
        } finally {
            release.complete(Unit)
            pending.join()
            clientJob.join()
            engineJob.join()
        }
    }

    @Test
    fun closeDeadlineStillClosesOwnedClientWhenCallDoesNotCooperate() = runNetworkTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var captured: HttpClient? = null
        // 引擎处理器运行于 Ktor 自身作用域；在请求插件内阻塞，才能验证登记请求不配合取消的期限。
        val blockingRequest = createClientPlugin("CloseDeadlineBlockingRequest") {
            onRequest { _, _ ->
                withContext(NonCancellable) {
                    entered.complete(Unit)
                    release.await()
                }
            }
        }
        val runtime = Dusk.create(DuskEnvironment(closeTimeoutMillis = 200)) {
            install(Network, NetworkConfiguration("https://fixture.invalid", clientFactory = { configure ->
                factory { respond("""{"id":"demo","displayName":"林远"}""") }.invoke {
                    configure()
                    install(blockingRequest)
                }.also { captured = it }
            }))
        }
        val network = runtime.service(Network.key)
        val pending = async { network.get("/", TestProfile.serializer()) }
        entered.await()
        try {
            assertFailsWith<DuskCloseException> { runtime.close() }
            assertTrue(captured!!.coroutineContext[Job]!!.isCancelled)
            assertTrue(runtime.snapshot().failedClosures.contains("network"))
            assertFailsWith<DuskLifecycleException> { network.get("/", TestProfile.serializer()) }
        } finally {
            release.complete(Unit)
            pending.join()
            captured!!.coroutineContext[Job]!!.join()
            captured!!.engine.coroutineContext[Job]!!.join()
        }
        assertEquals(0, network.activeRequests)
    }

    @Test
    fun invalidConfigurationFailsBeforeCreatingClient() = runNetworkTest {
        var creates = 0
        for (config in listOf(
            NetworkConfiguration("http://fixture.invalid"),
            NetworkConfiguration("https://user:secret@fixture.invalid"),
            NetworkConfiguration("https://fixture.invalid?token=secret"),
            NetworkConfiguration("https://fixture.invalid", requestTimeoutMillis = 0),
        )) {
            assertFailsWith<DuskInitializationException> {
                Dusk.create { install(Network, config.copy(clientFactory = { creates++; error("不应创建") })) }
            }
        }
        assertEquals(0, creates)
    }
}

internal fun runNetworkTest(block: suspend CoroutineScope.() -> Unit): TestResult = runTest {
    withContext(Dispatchers.Default, block)
}
