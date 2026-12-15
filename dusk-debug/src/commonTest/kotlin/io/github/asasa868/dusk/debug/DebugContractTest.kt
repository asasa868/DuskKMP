/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:25"
 * @version 0.1.0-alpha01
 * @description 调试观察、开关地址、敏感脱敏、本地数据与发布禁用的公共契约测试。
 */
package io.github.asasa868.dusk.debug

import io.github.asasa868.dusk.core.DuskContext
import io.github.asasa868.dusk.core.DuskEnvironment
import io.github.asasa868.dusk.core.DuskPlugin
import io.github.asasa868.dusk.core.DuskRuntime
import io.github.asasa868.dusk.core.DuskService
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.ResourceBinding
import io.github.asasa868.dusk.core.ServiceKey
import io.github.asasa868.dusk.core.di.BindingKey
import io.github.asasa868.dusk.core.di.BindingKind
import io.github.asasa868.dusk.core.di.DuskDI
import io.github.asasa868.dusk.core.plugin.DuskHost
import io.github.asasa868.dusk.core.plugin.PluginInstallState
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.ProcessRole
import io.github.asasa868.dusk.debug.data.DuskDataRow
import io.github.asasa868.dusk.debug.network.DuskNetworkRecord
import io.github.asasa868.dusk.debug.network.RecordBuffer
import io.github.asasa868.dusk.debug.plugin.DebugBuild
import io.github.asasa868.dusk.debug.plugin.DebugConfig
import io.github.asasa868.dusk.debug.plugin.DebugPlugin
import io.github.asasa868.dusk.network.HttpClientFactory
import io.github.asasa868.dusk.network.Network
import io.github.asasa868.dusk.network.NetworkConfiguration
import io.github.asasa868.dusk.network.http.DuskDebugBaseUrlCallFactory
import io.github.asasa868.dusk.network.http.DuskNetworkDebugHooks
import io.github.asasa868.dusk.network.http.DuskNetworkDebugInterceptor
import io.github.asasa868.dusk.network.http.NetworkBodyKind
import io.github.asasa868.dusk.network.http.NetworkBuilder
import io.github.asasa868.dusk.network.http.NetworkRequestInfo
import io.github.asasa868.dusk.network.http.NetworkResponseInfo
import io.github.asasa868.dusk.state.flags.FeatureFlagSource
import io.github.asasa868.dusk.state.flags.FeatureFlags
import io.github.asasa868.dusk.storage.plugin.StorageRuntime
import io.github.asasa868.dusk.storage.plugin.memoryStorage
import io.github.asasa868.dusk.storage.room.DatabaseFactory
import io.github.asasa868.dusk.storage.room.DatabaseHandle
import io.github.asasa868.dusk.storage.room.DatabaseRegistry
import io.github.asasa868.dusk.storage.room.DatabaseTable
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun mockFactory(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): HttpClientFactory =
    { configure -> HttpClient(MockEngine) { configure(); engine { addHandler(handler) } } }

private fun jsonHeaders(vararg extra: Pair<String, String>): Headers = Headers.build {
    append(HttpHeaders.ContentType, "application/json")
    extra.forEach { (name, value) -> append(name, value) }
}

private class HostedDebug(
    val host: DuskHost,
    val runtime: DuskRuntime,
    val debug: DuskDebug,
    val network: io.github.asasa868.dusk.network.DuskNetwork,
    val hooks: DuskNetworkDebugHooks,
)

private suspend fun hostDebug(
    clock: FakeClock = FakeClock(1_000L),
    baseUrl: String = "https://fixture.test",
    installNetworkFirst: Boolean = false,
    clientFactory: HttpClientFactory? = null,
    configure: (DuskHost, DuskNetworkDebugHooks) -> DebugConfig,
): HostedDebug {
    val hooks = DuskNetworkDebugHooks()
    val host = DuskHost(ProcessRole.MAIN)
    val debugConfig = configure(host, hooks)
    val builder = NetworkBuilder(NetworkConfiguration(
        baseUrl = baseUrl,
        allowInsecureHttp = baseUrl.startsWith("http://"),
        clientFactory = clientFactory ?: mockFactory { request ->
            if (request.url.encodedPath.contains("demo")) {
                respond(
                    content = """{"token":"tok-123","password":"pw-123","name":"ok"}""",
                    headers = jsonHeaders(HttpHeaders.SetCookie to "session=secret-cookie"),
                )
            } else {
                respond(content = """{"ok":true}""", headers = jsonHeaders())
            }
        },
    ))
    builder.observerFactory = hooks.observerFactory
    val networkConfig = builder.build()
    val plan = PluginPlan().apply {
        if (installNetworkFirst) {
            install(Network, networkConfig)
            install(DebugPlugin, debugConfig)
        } else {
            install(DebugPlugin, debugConfig)
            install(Network, networkConfig)
        }
    }
    val runtime = host.initialize(DuskEnvironment(clock = clock, closeTimeoutMillis = 1_000L), plan)
    return HostedDebug(host, runtime, runtime.service(DebugPlugin.key).debug, runtime.service(Network.key), hooks)
}

private class FakeClock(private val millis: Long) : kotlin.time.Clock {
    override fun now(): kotlin.time.Instant = kotlin.time.Instant.fromEpochMilliseconds(millis)
}

private class UserHandle : DatabaseHandle {
    var requestedLimit: Int = -1
    override fun tables(): List<String> = listOf("sqlite_sequence", "android_metadata", "room_master_table", "users")
    override suspend fun rows(table: String, limit: Int): DatabaseTable? {
        if (table != "users") return null
        requestedLimit = limit
        val rows = (1..minOf(limit, 520)).map { index ->
            listOf(index.toString(), "mail$index@example.com", "<binary:4 bytes>", "note-$index")
        }
        return DatabaseTable(listOf("id", "email", "avatar", "note"), rows, setOf("avatar"))
    }
    override suspend fun close() {}
}

class DebugContractTest {
    @Test fun capturesFrameworkTextAndRedactsBeforeBuffer() = runTest {
        withContext(Dispatchers.Default) {
            val hosted = hostDebug(configure = { _, hooks ->
                DebugConfig(enabled = true, build = DebugBuild.DEBUG, recordCapacity = 3, networkHooks = hooks)
            })
            try {
                assertTrue(hosted.debug.available)
                assertTrue(hosted.debug.captureActive)
                assertFalse(hosted.debug.lateInstall)
                hosted.network.get("/v1/demo?token=query-secret&safe=1", JsonElement.serializer()) {
                    header("Authorization", "Bearer secret-token")
                    header("X-Api-Key", "api-secret")
                    header("Accept", "application/json")
                }
                val records = withTimeout(2_000) { hosted.debug.records().first { it.isNotEmpty() } }
                val record = records.single()
                assertEquals("GET", record.method)
                assertEquals(200, record.status)
                assertEquals("text", record.bodyKind)
                assertFalse(record.url.contains("query-secret"))
                assertTrue(record.url.contains("token=***") && record.url.contains("safe=***"))
                assertEquals(listOf("***"), record.requestHeaders.entries.first { it.key.equals("Authorization", true) }.value)
                assertEquals(listOf("***"), record.requestHeaders.entries.first { it.key.equals("X-Api-Key", true) }.value)
                val preview = record.preview.orEmpty()
                assertTrue(preview.contains("\"token\":\"***\""))
                assertTrue(preview.contains("\"password\":\"***\""))
                assertFalse(preview.contains("tok-123") || preview.contains("pw-123"))
                assertEquals(1_000L, record.timestampMillis)
            } finally {
                hosted.host.close()
            }
        }
    }

    @Test fun ringBufferEvictsOldestAndClearResetsIds() = runTest {
        withContext(Dispatchers.Default) {
            val hosted = hostDebug(configure = { _, hooks ->
                DebugConfig(enabled = true, build = DebugBuild.DEBUG, recordCapacity = 3, networkHooks = hooks)
            })
            try {
                repeat(5) { index -> hosted.network.get("/v1/demo/$index", JsonElement.serializer()) }
                val records = withTimeout(2_000) { hosted.debug.records().first { it.size == 3 } }
                assertEquals(listOf(3L, 4L, 5L), records.map { it.id })
                assertTrue(records.all { it.status == 200 })
                val copy = hosted.debug.records().value
                hosted.debug.clearRecords()
                assertTrue(hosted.debug.records().value.isEmpty())
                assertEquals(3, copy.size)
                hosted.debug.captureActive = false
                hosted.network.get("/v1/demo/off", JsonElement.serializer())
                assertEquals(emptyList(), hosted.debug.records().value)
                hosted.debug.captureActive = true
                hosted.network.get("/v1/demo/on", JsonElement.serializer())
                val after = withTimeout(2_000) { hosted.debug.records().first { it.isNotEmpty() } }
                assertEquals(1L, after.single().id)
            } finally {
                hosted.host.close()
            }
        }
    }

    @Test fun lateInstallAndReleaseDisableCapture() = runTest {
        withContext(Dispatchers.Default) {
            val late = hostDebug(installNetworkFirst = true, configure = { _, hooks ->
                DebugConfig(enabled = true, build = DebugBuild.DEBUG, networkHooks = hooks)
            })
            try {
                assertTrue(late.debug.available)
                assertTrue(late.debug.lateInstall)
                assertFalse(late.debug.captureActive)
                late.debug.captureActive = true
                assertFalse(late.debug.captureActive)
                late.network.get("/v1/demo", JsonElement.serializer())
                try {
                    withTimeout(150) { late.debug.records().first { it.isNotEmpty() } }
                } catch (_: TimeoutCancellationException) {
                }
                assertTrue(late.debug.records().value.isEmpty())
                assertTrue(late.debug.exportDiagnostics().contains("lateInstall=true"))
            } finally {
                late.host.close()
            }

            val storage = StorageRuntime(memoryStorage())
            storage.store("demo").put("token", "secret-value")
            val registry = DatabaseRegistry()
            registry.register("app", DatabaseFactory { UserHandle() })
            val released = hostDebug(configure = { host, hooks ->
                DebugConfig(
                    enabled = true, build = DebugBuild.RELEASE, networkHooks = hooks, storage = storage,
                    databaseRegistry = registry, host = host,
                )
            })
            try {
                assertFalse(released.debug.available)
                released.debug.captureActive = true
                assertFalse(released.debug.captureActive)
                assertIs<Outcome.Unsupported>(released.debug.setBaseUrl("https://fixture.test"))
                released.debug.overrideFlag("demo", "on")
                assertTrue(released.debug.flagOverrides().isEmpty())
                released.network.get("/v1/demo", JsonElement.serializer())
                try {
                    withTimeout(150) { released.debug.records().first { it.isNotEmpty() } }
                } catch (_: TimeoutCancellationException) {
                }
                assertTrue(released.debug.records().value.isEmpty())
                assertTrue(released.debug.dataStoreNames().isEmpty())
                assertTrue(released.debug.dataStoreEntries("demo").isEmpty())
                assertTrue(released.debug.roomDatabaseNames().isEmpty())
                assertTrue(released.debug.rows("app", "users").isEmpty())
                assertTrue(released.debug.diBindings().isEmpty())
                assertNull(released.debug.initializationSnapshot())
                val export = released.debug.exportDiagnostics()
                assertTrue(export.contains("enabled=false"))
                assertTrue(export.contains("network.records=0"))
                assertFalse(export.contains("secret-value"))
            } finally {
                released.host.close()
                storage.close()
                registry.close()
            }
        }
    }

    @Test fun metadataKindsAndPreviewBounds() {
        val buffer = RecordBuffer(32)
        val interceptor = DuskNetworkDebugInterceptor(buffer, previewBytes = 1024, captureActive = { true }, nowMillis = { 77L })
        val request = NetworkRequestInfo(
            "GET", "https://user:pass@fixture.test/path?secret=abc#frag",
            mapOf("Authorization" to listOf("Bearer x"), "X-Api-Key" to listOf("key"), "Accept" to listOf("application/json")),
            0L,
        )
        fun response(kind: NetworkBodyKind, preview: String? = null, bytes: Long?, truncated: Boolean = false) =
            NetworkResponseInfo(
                status = 200, headers = mapOf("Set-Cookie" to listOf("session=abc"), "Content-Type" to listOf("application/octet-stream")),
                contentType = "application/octet-stream", contentEncoding = null, contentLength = bytes,
                durationMillis = 12, bodyKind = kind, bodyBytes = bytes, bodyPreview = preview, bodyTruncated = truncated,
            )
        interceptor.response(request, response(NetworkBodyKind.BINARY, null, 4096))
        interceptor.response(request, response(NetworkBodyKind.COMPRESSED, null, 2048))
        interceptor.response(request, response(NetworkBodyKind.EVENT_STREAM, "data: x\n\n", 9))
        interceptor.response(request, response(NetworkBodyKind.TEXT, "{\"password\":\"pw\",\"name\":\"ok\"}", 31))
        interceptor.response(request, response(NetworkBodyKind.TEXT, "x".repeat(1025), 1025))
        interceptor.response(request, response(NetworkBodyKind.TEXT, "y".repeat(1500), 1500, truncated = true))
        interceptor.response(request, response(NetworkBodyKind.TOO_LARGE, null, 70_000))
        interceptor.response(request, response(NetworkBodyKind.EMPTY, "", 0))
        interceptor.response(request, response(NetworkBodyKind.OMITTED, null, null))
        val records = buffer.snapshot()
        assertEquals(9, records.size)
        assertEquals(
            listOf("binary", "compressed", "event_stream", "text", "over_limit", "over_limit", "over_limit", "empty", "omitted"),
            records.map { it.bodyKind },
        )
        assertTrue(records.filter { it.bodyKind != "text" }.all { it.preview == null })
        assertEquals("{\"password\":\"***\",\"name\":\"ok\"}", records[3].preview)
        records.forEach { record ->
            assertFalse(record.url.contains("user") || record.url.contains("pass") || record.url.contains("abc"))
            assertEquals("***", record.responseHeaders.getValue("Set-Cookie").single())
            assertEquals("***", record.requestHeaders.getValue("Authorization").single())
            assertEquals("***", record.requestHeaders.getValue("X-Api-Key").single())
            assertEquals(77L, record.timestampMillis)
        }
        assertEquals(listOf(1L, 2L), buffer.snapshot().take(2).map { it.id })
        val disabled = DuskNetworkDebugInterceptor(buffer, 16, { false }, { 1L })
        disabled.response(request, response(NetworkBodyKind.TEXT, "ok", 2))
        disabled.failure(request, "network_error", 5)
        assertEquals(9, buffer.snapshot().size)
        assertFails { RecordBuffer(0) }
        assertFails { RecordBuffer(10_001) }
        val defaultBuffer = RecordBuffer()
        repeat(250) { defaultBuffer.add(DuskNetworkRecord(method = "GET", url = "https://x/$it", status = 200, durationMillis = 1)) }
        assertEquals(200, defaultBuffer.snapshot().size)
        assertEquals(51L, defaultBuffer.snapshot().first().id)
        assertEquals(250L, defaultBuffer.snapshot().last().id)
    }

    @Test fun flagsBaseUrlBindingsSnapshotAndFactoryRewrite() = runTest {
        withContext(Dispatchers.Default) {
            val flags = FeatureFlags(FeatureFlagSource { emptyMap() }, builtIn = mapOf("alpha" to "1", "beta" to "off"))
            val di = DuskDI()
            di.put(BindingKey<String>("api", "root", "primary"), "service")
            di.lazyPut(BindingKey<Int>("lazy", "root")) { 1 }
            di.factory(BindingKey<Boolean>("factory", "scope")) { true }
            val hosted = hostDebug(configure = { host, _ ->
                DebugConfig(
                    enabled = true, build = DebugBuild.DEBUG, flags = flags, di = di, host = host,
                    allowedBaseUrls = setOf("https://fixture.test", "https://alt.test/base"),
                )
            })
            try {
                hosted.debug.overrideFlag("alpha", "2")
                assertEquals("2", flags.string("alpha"))
                assertEquals(mapOf("alpha" to "2"), hosted.debug.flagOverrides())
                hosted.debug.overrideFlag("alpha", null)
                assertEquals("1", flags.string("alpha"))
                assertTrue(hosted.debug.flagOverrides().isEmpty())

                assertIs<Outcome.Failure>(hosted.debug.setBaseUrl("https://evil.test"))
                assertIs<Outcome.Failure>(hosted.debug.setBaseUrl("https://fixture.test?x=1"))
                assertIs<Outcome.Failure>(hosted.debug.setBaseUrl("https://user@fixture.test"))
                assertIs<Outcome.Failure>(hosted.debug.setBaseUrl("ftp://fixture.test"))
                assertNull(hosted.debug.baseUrl.value)
                assertIs<Outcome.Value<Unit>>(hosted.debug.setBaseUrl("https://alt.test/base/"))
                assertEquals("https://alt.test/base", hosted.debug.baseUrl.value)
                hosted.debug.clearBaseUrl()
                assertNull(hosted.debug.baseUrl.value)

                val bindings = hosted.debug.diBindings().associateBy { it.name }
                assertEquals(setOf("api", "lazy", "factory"), bindings.keys)
                assertEquals(BindingKind.SINGLETON, bindings.getValue("api").kind)
                assertEquals("primary", bindings.getValue("api").tag)
                val snapshot = hosted.debug.initializationSnapshot()
                assertTrue(snapshot != null && snapshot.phase == io.github.asasa868.dusk.core.DuskPhase.READY)
                assertTrue(snapshot.entries.any { it.key == "debug" && it.state == PluginInstallState.INSTALLED })
            } finally {
                hosted.host.close()
            }

            val urls = mutableListOf<String>()
            var override: String? = null
            val firstStarted = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            var slow = false
            val delegate: HttpClientFactory = { configure ->
                HttpClient(MockEngine) {
                    configure()
                    engine {
                        addHandler { request ->
                            urls += request.url.toString()
                            if (slow && request.url.encodedPath.endsWith("/slow")) {
                                firstStarted.complete(Unit)
                                releaseFirst.await()
                            }
                            respond("""{"ok":true}""", headers = jsonHeaders())
                        }
                    }
                }
            }
            val factory = DuskDebugBaseUrlCallFactory({ override }, "https://api.test/base", delegate)
            val runtime = io.github.asasa868.dusk.core.Dusk.create {
                install(Network, NetworkConfiguration("https://api.test/base", clientFactory = factory))
            }
            try {
                val network = runtime.service(Network.key)
                network.get("/v1/item?x=1", JsonElement.serializer())
                assertEquals("https://api.test/base/v1/item?x=1", urls.last())
                override = "https://alt.test/dev"
                network.get("/v1/item?x=1", JsonElement.serializer())
                assertEquals("https://alt.test/dev/v1/item?x=1", urls.last())
                slow = true
                val pending = async { network.get("/slow", JsonElement.serializer()) }
                firstStarted.await()
                override = "https://third.test/x"
                releaseFirst.complete(Unit)
                pending.await()
                assertEquals("https://alt.test/dev/slow", urls.last())
                network.get("/v2/next", JsonElement.serializer())
                assertEquals("https://third.test/x/v2/next", urls.last())
                override = null
                network.get("/v1/item", JsonElement.serializer())
                assertEquals("https://api.test/base/v1/item", urls.last())
            } finally {
                runtime.close()
            }
        }
    }

    @Test fun independentMemoryLocationsKeepSeededValues() = runTest {
        val a = StorageRuntime(memoryStorage(mapOf("same" to mapOf("key" to "one"))))
        val b = StorageRuntime(memoryStorage())
        try {
            val first = a.store("same")
            val second = b.store("same")
            assertEquals("one", first.get("key"))
            assertNull(second.get("key"))
            second.put("key", "two")
            assertEquals("one", a.snapshot("same")?.get("key"))
        } finally {
            a.close()
            b.close()
        }
    }

    @Test fun localDataLimitsMasksAndExportOmitsSecrets() = runTest {
        withContext(Dispatchers.Default) {
            val storage = StorageRuntime(memoryStorage())
            val store = storage.store("demo")
            store.writeAll(mapOf(
                "profile" to "visible",
                "auth_token" to "secret-value",
                "blob" to "a\u0000b",
            ))
            val registry = DatabaseRegistry()
            val handle = UserHandle()
            registry.register("app", DatabaseFactory { handle })
            val hosted = hostDebug(clock = FakeClock(1234L), configure = { host, hooks ->
                DebugConfig(
                    enabled = true, build = DebugBuild.DEBUG, networkHooks = hooks, storage = storage,
                    databaseRegistry = registry, host = host, allowedBaseUrls = setOf("https://alt.test"),
                )
            })
            try {
                hosted.network.get("/v1/profile?id=secret", JsonElement.serializer()) {
                    header("Authorization", "Bearer top-secret")
                }
                withTimeout(2_000) { hosted.debug.records().first { it.isNotEmpty() } }
                hosted.debug.setBaseUrl("https://alt.test")
                assertEquals(listOf("demo"), hosted.debug.dataStoreNames())
                val entries = hosted.debug.dataStoreEntries("demo").associateBy { it.key }
                assertEquals("visible", entries.getValue("profile").value)
                assertTrue(entries.getValue("auth_token").masked)
                assertEquals("***", entries.getValue("auth_token").value)
                assertEquals("secret-value".encodeToByteArray().size.toLong(), entries.getValue("auth_token").sizeBytes)
                assertTrue(entries.getValue("blob").binary)
                assertNull(entries.getValue("blob").value)
                assertEquals(3L, entries.getValue("blob").sizeBytes)
                assertTrue(hosted.debug.dataStoreEntries("missing").isEmpty())

                assertIs<Outcome.Value<*>>(registry.open("app"))
                assertEquals(listOf("app"), hosted.debug.roomDatabaseNames())
                assertEquals(listOf("users"), hosted.debug.roomTables("app"))
                assertTrue(hosted.debug.roomTables("missing").isEmpty())
                assertTrue(hosted.debug.rows("app", "sqlite_sequence").isEmpty())
                assertTrue(hosted.debug.rows("missing", "users").isEmpty())
                val rows: List<DuskDataRow> = hosted.debug.rows("app", "users", 1000)
                assertEquals(500, rows.size)
                assertEquals(500, handle.requestedLimit)
                assertEquals(listOf("id", "email", "avatar", "note"), rows.first().columns)
                assertEquals("***", rows.first().values[1])
                assertEquals(listOf("email"), rows.first().maskedColumns.toList())
                assertEquals(setOf("avatar"), rows.first().binaryColumns)
                assertEquals("<binary:4 bytes>", rows.first().values[2])
                assertEquals("note-1", rows.first().values[3])
                assertEquals(1, hosted.debug.rows("app", "users", 0).size)
                assertEquals(2, hosted.debug.rows("app", "users", 2).size)

                val export = hosted.debug.exportDiagnostics()
                assertTrue(export.contains("enabled=true"))
                assertTrue(export.contains("network.records=1"))
                assertTrue(export.contains("dataStores=demo:3"))
                assertTrue(export.contains("databases=app:1"))
                assertTrue(export.contains("baseUrl.override=true"))
                assertTrue(export.contains("network.statuses=200:1"))
                assertTrue(export.contains("network.kinds=text:1"))
                listOf(
                    "secret-value", "top-secret", "id=secret", "https://alt.test", "visible", "profile",
                    "Bearer", "\"token\"", "example.com",
                ).forEach { secret -> assertFalse(export.contains(secret), "导出泄漏 $secret") }
            } finally {
                hosted.host.close()
                storage.close()
                registry.close()
            }
        }
    }

    @Test fun directRawClientIsNotObservedAndDisabledConfigSkipsHooks() = runTest {
        withContext(Dispatchers.Default) {
            val direct = HttpClient(MockEngine) {
                engine { addHandler { respond("""{"ok":true}""", headers = jsonHeaders()) } }
            }
            direct.get("https://fixture.test/v1/direct")
            direct.close()

            val hosted = hostDebug(configure = { _, _ -> DebugConfig(enabled = false, build = DebugBuild.DEBUG) })
            try {
                assertFalse(hosted.debug.available)
                assertFalse(hosted.debug.captureActive)
                hosted.network.get("/v1/demo", JsonElement.serializer())
                assertTrue(hosted.debug.exportDiagnostics().contains("enabled=false"))
                assertEquals(0, hosted.debug.records().value.size)
            } finally {
                hosted.host.close()
            }
        }
    }
}
