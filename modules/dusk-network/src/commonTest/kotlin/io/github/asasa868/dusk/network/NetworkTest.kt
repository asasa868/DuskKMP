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
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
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

    @Test
    fun failoverUsesExplicitBackupAndPreservesFrozenPathQueryAndOrdinaryHeaderMultiplicity() = runNetworkTest {
        val requests = mutableListOf<HttpRequestData>()
        var configured = 0
        var applicationPluginCalls = 0
        val applicationPlugin = createClientPlugin("SinglePassApplicationPlugin") {
            onRequest { _, _ -> applicationPluginCalls++ }
        }
        val client = HttpClient(MockEngine) {
            expectSuccess = false
            followRedirects = false
            install(applicationPlugin)
            install(HttpTimeout) { requestTimeoutMillis = 2_000 }
            engine {
                addHandler { request ->
                    requests += request
                    if (request.url.host == "primary.invalid") throw ConnectTimeoutException("主地址连接超时")
                    respond("ok")
                }
            }
        }
        val policy = DuskFailoverPolicy(listOf("https://backup.invalid"))
        installDomainFailover(client, "https://primary.invalid/base", policy)
        try {
            val response = client.get("https://primary.invalid/base/v1/%2Fitem?tag=one&tag=two&plus=a%2Bb") {
                configured++
                headers.append("X-Multi", "first")
                headers.append("X-Multi", "second")
                headers.append(HttpHeaders.Authorization, "sensitive")
                headers.append(HttpHeaders.Cookie, "session=sensitive")
                headers.append("X-Api-Key", "secret-key")
                headers.append("X-Auth-Token", "secret-token")
                headers.append("X-Session-Id", "secret-session")
                headers.append("X-Trace-Id", "trace-1")
            }
            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(2, requests.size)
            assertEquals("primary.invalid", requests[0].url.host)
            assertEquals("backup.invalid", requests[1].url.host)
            assertEquals(requests[0].url.encodedPath, requests[1].url.encodedPath)
            assertEquals(requests[0].url.encodedQuery, requests[1].url.encodedQuery)
            assertEquals("/base/v1/%2Fitem", requests[1].url.encodedPath)
            assertEquals("tag=one&tag=two&plus=a%2Bb", requests[1].url.encodedQuery)
            assertEquals(listOf("first", "second"), requests[1].headers.getAll("X-Multi"))
            assertEquals(null, requests[1].headers[HttpHeaders.Authorization])
            assertEquals(null, requests[1].headers[HttpHeaders.Cookie])
            assertEquals(null, requests[1].headers["X-Api-Key"])
            assertEquals(null, requests[1].headers["X-Auth-Token"])
            assertEquals(null, requests[1].headers["X-Session-Id"])
            assertEquals("trace-1", requests[1].headers["X-Trace-Id"])
            assertEquals(1, configured)
            assertEquals(1, applicationPluginCalls)
        } finally { client.close() }
    }

    @Test
    fun failoverAdvancesThroughEachDeclaredBackupAndHonorsExplicitHeaderAuthorization() = runNetworkTest {
        val requests = mutableListOf<HttpRequestData>()
        val client = HttpClient(MockEngine) {
            expectSuccess = false
            followRedirects = false
            engine {
                addHandler { request ->
                    requests += request
                    if (request.url.host != "backup-two.invalid") throw ConnectTimeoutException("连接超时")
                    respond("ok")
                }
            }
        }
        installDomainFailover(
            client,
            "https://primary.invalid",
            DuskFailoverPolicy(
                backupBaseUrls = listOf("https://backup-one.invalid", "https://backup-two.invalid"),
                forwardSensitiveHeaders = setOf("Authorization"),
            ),
        )
        try {
            val response = client.get("https://primary.invalid/read") {
                headers.append(HttpHeaders.Authorization, "allowed")
                headers.append(HttpHeaders.Cookie, "blocked")
                headers.append("X-Api-Key", "blocked")
            }

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(
                listOf("primary.invalid", "backup-one.invalid", "backup-two.invalid"),
                requests.map { it.url.host },
            )
            assertEquals("allowed", requests[2].headers[HttpHeaders.Authorization])
            assertEquals(null, requests[2].headers[HttpHeaders.Cookie])
            assertEquals(null, requests[2].headers["X-Api-Key"])
        } finally { client.close() }
    }

    @Test
    fun existingNetworkPluginKeepsThePrimaryDestinationAndRepeatedHeaders() = runNetworkTest {
        var captured: HttpRequestData? = null
        val runtime = Dusk.create {
            install(Network, NetworkConfiguration("https://primary.invalid/base", clientFactory = factory { request ->
                captured = request
                respond("""{"id":"demo","displayName":"林远"}""")
            }))
        }
        try {
            runtime.service(Network.key).get("/v1/%2Fitem?tag=one&tag=two&plus=a%2Bb", TestProfile.serializer()) {
                headers.append("X-Multi", "first")
                headers.append("X-Multi", "second")
            }
            assertEquals("primary.invalid", captured!!.url.host)
            assertEquals("/base/v1/%2Fitem", captured!!.url.encodedPath)
            assertEquals("tag=one&tag=two&plus=a%2Bb", captured!!.url.encodedQuery)
            assertEquals(listOf("first", "second"), captured!!.headers.getAll("X-Multi"))
        } finally { runtime.close() }
    }

    @Test
    fun failoverDoesNotRetryNonTimeoutFailuresOrHttpResponses() = runNetworkTest {
        for (failureResponse in listOf(false, true)) {
            var requests = 0
            val client = HttpClient(MockEngine) {
                expectSuccess = false
                followRedirects = false
                engine {
                    addHandler {
                        requests++
                        if (failureResponse) respond("failed", HttpStatusCode.ServiceUnavailable)
                        else throw IllegalStateException("不可重试的网络失败")
                    }
                }
            }
            installDomainFailover(client, "https://primary.invalid", DuskFailoverPolicy(listOf("https://backup.invalid")))
            try {
                if (failureResponse) assertEquals(HttpStatusCode.ServiceUnavailable, client.get("https://primary.invalid/").status)
                else assertFailsWith<IllegalStateException> { client.get("https://primary.invalid/") }
                assertEquals(1, requests)
            } finally { client.close() }
        }
    }

    @Test
    fun failoverConfigurationRejectsCustomOrInsecureTransportsBeforeCreation() = runNetworkTest {
        var creates = 0
        for ((network, policy) in listOf(
            NetworkConfiguration("https://primary.invalid") to DuskFailoverPolicy(listOf("http://backup.invalid")),
            NetworkConfiguration("http://primary.invalid", allowInsecureHttp = true) to DuskFailoverPolicy(listOf("https://backup.invalid")),
            NetworkConfiguration("https://primary.invalid", clientFactory = { creates++; error("不应创建") }) to
                DuskFailoverPolicy(listOf("https://backup.invalid")),
            NetworkConfiguration("https://primary.invalid") to DuskFailoverPolicy(listOf("https://backup.invalid/path")),
        )) {
            assertFailsWith<DuskInitializationException> {
                Dusk.create {
                    install(NetworkWithFailover, NetworkFailoverConfiguration(network, policy))
                }
            }
        }
        assertEquals(0, creates)
    }

    @Test
    fun networkFailureDiagnosticsRemainBoundToEachConcurrentRequest() = runNetworkTest {
        val failures = (1..32).map { index ->
            async {
                NetworkException(DuskFailure("请求失败", "network_transport", FailureCategory.TRANSPORT, "request-" + index))
                    .diagnostic
            }
        }.map { it.await() }
        assertEquals((1..32).map { "request-" + it }, failures.map { it.correlationId })
        assertTrue(failures.all { it.category == "network" && it.code == "network_transport" })
    }

    @Test
    fun failoverConfigurationFreezesCallerOwnedCollections() {
        val backups = mutableListOf("https://backup.invalid")
        val headers = mutableSetOf("Authorization")
        val frozen = NetworkWithFailover.freeze(
            NetworkFailoverConfiguration(
                NetworkConfiguration("https://primary.invalid"),
                DuskFailoverPolicy(backups, forwardSensitiveHeaders = headers),
            ),
        )
        backups.clear()
        headers.clear()
        assertEquals(listOf("https://backup.invalid"), frozen.policy.backupBaseUrls)
        assertEquals(setOf("Authorization"), frozen.policy.forwardSensitiveHeaders)
    }

    @Test
    fun retryNetworkRetriesOnlyTimeoutAndPreservesCancellationAndBusinessFailure() = runNetworkTest {
        var calls = 0
        val value = retryNetwork(RetryPolicy(maxAttempts = 3, initialDelayMillis = 0, maxDelayMillis = 0)) {
            calls++
            if (calls < 3) throw NetworkException(DuskFailure("暂时超时", "network_timeout", FailureCategory.TIMEOUT))
            "ready"
        }
        assertEquals("ready", value)
        assertEquals(3, calls)

        calls = 0
        assertFailsWith<NetworkException> {
            retryNetwork(RetryPolicy(maxAttempts = 4, initialDelayMillis = 0, maxDelayMillis = 0)) {
                calls++
                throw NetworkException(DuskFailure("拒绝", "business_denied", FailureCategory.BUSINESS))
            }
        }
        assertEquals(1, calls)
        assertFailsWith<CancellationException> {
            retryNetwork(RetryPolicy(maxAttempts = 4, initialDelayMillis = 0, maxDelayMillis = 0)) {
                throw CancellationException("取消")
            }
        }
    }

    @Test
    fun retryNetworkStopsWhenTotalBudgetExpires() = runNetworkTest {
        var calls = 0
        val failure = assertFailsWith<NetworkException> {
            retryNetwork(RetryPolicy(maxAttempts = 10, initialDelayMillis = 20, maxDelayMillis = 20, totalTimeoutMillis = 45)) {
                calls++
                throw NetworkException(DuskFailure("暂时超时", "network_timeout", FailureCategory.TIMEOUT, "request-budget"))
            }
        }
        assertEquals(FailureCategory.TIMEOUT, failure.failure.category)
        assertEquals("request-budget", failure.failure.correlationId)
        assertTrue(calls in 1..3)
    }

    @Test
    fun networkResultCapturesOnlyStructuredNetworkFailures() = runNetworkTest {
        assertEquals(NetworkResult.Success("ready"), networkResult { "ready" })

        val expectedFailure = DuskFailure("服务暂不可用", "network_unavailable", FailureCategory.TRANSPORT)
        assertEquals(
            NetworkResult.Failure(expectedFailure),
            networkResult<String> { throw NetworkException(expectedFailure) },
        )

        assertFailsWith<CancellationException> {
            networkResult<String> { throw CancellationException("取消") }
        }
        assertFailsWith<IllegalStateException> {
            networkResult<String> { throw IllegalStateException("adapter bug") }
        }
    }

    @Test
    fun retryNetworkHonorsAttemptLimitAndDefaultSingleAttempt() = runNetworkTest {
        var calls = 0
        val timeout = NetworkException(DuskFailure("连接超时", "network_timeout", FailureCategory.TIMEOUT))

        assertFailsWith<NetworkException> {
            retryNetwork(RetryPolicy(maxAttempts = 2, initialDelayMillis = 0, maxDelayMillis = 0)) {
                calls++
                throw timeout
            }
        }
        assertEquals(2, calls)

        calls = 0
        assertFailsWith<NetworkException> {
            retryNetwork {
                calls++
                throw timeout
            }
        }
        assertEquals(1, calls)
    }

    @Test
    fun failoverOnlyReplaysBodylessReadRequestsAndHonorsAttemptBudget() = runNetworkTest {
        val requests = mutableListOf<HttpRequestData>()
        val client = HttpClient(MockEngine) {
            expectSuccess = false
            followRedirects = false
            engine {
                addHandler { request ->
                    requests += request
                    throw ConnectTimeoutException("连接超时")
                }
            }
        }
        installDomainFailover(
            client,
            "https://primary.invalid",
            DuskFailoverPolicy(
                backupBaseUrls = listOf("https://backup-one.invalid", "https://backup-two.invalid"),
                maxAttempts = 2,
            ),
        )

        try {
            assertFailsWith<ConnectTimeoutException> {
                client.request("https://primary.invalid/write") { method = HttpMethod.Post }
            }
            assertEquals(listOf("primary.invalid"), requests.map { it.url.host })

            requests.clear()
            assertFailsWith<ConnectTimeoutException> {
                client.request("https://primary.invalid/read-with-body") {
                    method = HttpMethod.Get
                    setBody("not replayable")
                }
            }
            assertEquals(listOf("primary.invalid"), requests.map { it.url.host })

            requests.clear()
            assertFailsWith<ConnectTimeoutException> {
                client.get("https://primary.invalid/read")
            }
            assertEquals(listOf("primary.invalid", "backup-one.invalid"), requests.map { it.url.host })
        } finally {
            client.close()
        }
    }

    @Test
    fun networkWithRetryReplaysFrozenBodylessReadsAndRunsCallerConfigurationOnce() = runNetworkTest {
        val requests = mutableListOf<HttpRequestData>()
        var configured = 0
        val runtime = Dusk.create {
            install(NetworkWithRetry, NetworkRetryConfiguration(
                NetworkConfiguration("https://primary.invalid", clientFactory = factory { request ->
                    requests += request
                    if (requests.size < 3) throw ConnectTimeoutException("连接超时")
                    respond("""{"id":"demo","displayName":"林远"}""")
                }),
                RetryPolicy(maxAttempts = 3, initialDelayMillis = 0, maxDelayMillis = 0),
            ))
        }
        try {
            val profile = runtime.service(Network.key).get("/v1/profiles/demo", TestProfile.serializer()) {
                configured++
                header("X-Multi", "first")
            }

            assertEquals(TestProfile("demo", "林远"), profile)
            assertEquals(3, requests.size)
            assertEquals(1, configured)
            assertEquals(listOf("first", "first", "first"), requests.map { it.headers["X-Multi"] })
            assertEquals(1, requests.map { it.url.toString() }.toSet().size)
        } finally { runtime.close() }
    }

    @Test
    fun networkWithRetryKeepsNonTimeoutAndBodyRequestsSingleShot() = runNetworkTest {
        var timeoutCalls = 0
        val timeoutRuntime = Dusk.create {
            install(NetworkWithRetry, NetworkRetryConfiguration(
                NetworkConfiguration("https://primary.invalid", clientFactory = factory {
                    timeoutCalls++
                    throw ConnectTimeoutException("连接超时")
                }),
                RetryPolicy(maxAttempts = 4, initialDelayMillis = 0, maxDelayMillis = 0),
            ))
        }
        try {
            assertFailsWith<NetworkException> {
                timeoutRuntime.service(Network.key).get("/write", TestProfile.serializer()) {
                    method = HttpMethod.Post
                    setBody("payload")
                }
            }
            assertEquals(1, timeoutCalls)
        } finally { timeoutRuntime.close() }

        var httpCalls = 0
        val httpRuntime = Dusk.create {
            install(NetworkWithRetry, NetworkRetryConfiguration(
                NetworkConfiguration("https://primary.invalid", clientFactory = factory {
                    httpCalls++
                    respond("boom", HttpStatusCode.ServiceUnavailable)
                }),
                RetryPolicy(maxAttempts = 4, initialDelayMillis = 0, maxDelayMillis = 0),
            ))
        }
        try {
            val error = assertFailsWith<NetworkException> {
                httpRuntime.service(Network.key).get("/read", TestProfile.serializer())
            }

            assertEquals(FailureCategory.HTTP, error.failure.category)
            assertEquals(1, httpCalls)
        } finally { httpRuntime.close() }
    }

    @Test
    fun networkWithRetrySharesOneTotalBudgetAcrossAttempts() = runNetworkTest {
        var calls = 0
        val runtime = Dusk.create {
            install(NetworkWithRetry, NetworkRetryConfiguration(
                NetworkConfiguration(
                    "https://primary.invalid",
                    requestTimeoutMillis = 5_000,
                    clientFactory = factory {
                        calls++
                        throw ConnectTimeoutException("连接超时")
                    },
                ),
                RetryPolicy(maxAttempts = 100, initialDelayMillis = 20, maxDelayMillis = 20, totalTimeoutMillis = 50),
            ))
        }
        try {
            val error = assertFailsWith<NetworkException> {
                runtime.service(Network.key).get("/read", TestProfile.serializer())
            }

            assertEquals(FailureCategory.TIMEOUT, error.failure.category)
            assertTrue(calls in 1..4)
        } finally { runtime.close() }
    }

    @Test
    fun networkRetryRejectsTrivialPolicyAndCoexistsWithNoOtherNetworkPlugin() = runNetworkTest {
        var creates = 0
        assertFailsWith<DuskInitializationException> {
            Dusk.create {
                install(NetworkWithRetry, NetworkRetryConfiguration(
                    NetworkConfiguration("https://primary.invalid", clientFactory = factory {
                        creates++
                        respond("ok")
                    }),
                    RetryPolicy(maxAttempts = 1),
                ))
            }
        }
        assertFailsWith<DuskInitializationException> {
            Dusk.create {
                install(NetworkWithRetry, NetworkRetryConfiguration(
                    NetworkConfiguration("https://primary.invalid"),
                    RetryPolicy(maxAttempts = 2),
                ))
                install(NetworkWithFailover, NetworkFailoverConfiguration(
                    NetworkConfiguration("https://primary.invalid"),
                    DuskFailoverPolicy(listOf("https://backup.invalid")),
                ))
            }
        }
        val borrowed = HttpClient(MockEngine) { engine { addHandler { respond("ok") } } }
        try {
            assertFailsWith<DuskInitializationException> {
                Dusk.create {
                    install(NetworkWithRetry, NetworkRetryConfiguration(
                        NetworkConfiguration("https://primary.invalid", client = borrowed),
                        RetryPolicy(maxAttempts = 2),
                    ))
                }
            }
        } finally { borrowed.close() }
        assertEquals(0, creates)
    }
}

internal fun runNetworkTest(block: suspend CoroutineScope.() -> Unit): TestResult = runTest {
    withContext(Dispatchers.Default, block)
}
