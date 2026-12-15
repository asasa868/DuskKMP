/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 16:10"
 * @version 0.1.0-alpha01
 * @description 阶段八设备验收：双容器隔离与替身、真实调试观察与面板、真实 Room 限行脱敏及发布禁用。
 */
package io.github.asasa868.dusk.samples.android

import android.content.Intent
import android.graphics.Bitmap
import android.util.Log
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import io.github.asasa868.dusk.core.DuskContext
import io.github.asasa868.dusk.core.DuskEnvironment
import io.github.asasa868.dusk.core.DuskPlugin
import io.github.asasa868.dusk.core.DuskRuntime
import io.github.asasa868.dusk.core.DuskService
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.ResourceBinding
import io.github.asasa868.dusk.core.ServiceKey
import io.github.asasa868.dusk.core.di.BindingKey
import io.github.asasa868.dusk.core.di.DuskDI
import io.github.asasa868.dusk.core.plugin.DuskHost
import io.github.asasa868.dusk.core.plugin.PluginInstallState
import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.core.plugin.ProcessRole
import io.github.asasa868.dusk.core.system.Permission
import io.github.asasa868.dusk.core.system.PermissionStatus
import io.github.asasa868.dusk.debug.DuskDebug
import io.github.asasa868.dusk.debug.plugin.DebugBuild
import io.github.asasa868.dusk.debug.plugin.DebugConfig
import io.github.asasa868.dusk.debug.plugin.DebugPlugin
import io.github.asasa868.dusk.network.DuskNetwork
import io.github.asasa868.dusk.network.Network
import io.github.asasa868.dusk.network.NetworkConfiguration
import io.github.asasa868.dusk.network.NetworkException
import io.github.asasa868.dusk.network.http.DuskDebugBaseUrlCallFactory
import io.github.asasa868.dusk.network.http.DuskNetworkDebugHooks
import io.github.asasa868.dusk.network.http.NetworkBuilder
import io.github.asasa868.dusk.state.flags.FeatureFlagSource
import io.github.asasa868.dusk.state.flags.FeatureFlags
import io.github.asasa868.dusk.storage.plugin.StorageRuntime
import io.github.asasa868.dusk.storage.plugin.androidStorage
import io.github.asasa868.dusk.storage.room.RoomHandle
import io.github.asasa868.dusk.storage.room.DatabaseRegistry
import io.github.asasa868.dusk.testing.harness.DuskEventRecorder
import io.github.asasa868.dusk.testing.harness.DuskTestHarness
import io.ktor.client.request.header
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.FileOutputStream
import org.junit.Test

private class DeviceHarnessService(val id: String) : DuskService() {
    var closed: Int = 0
    override suspend fun close() { closed++ }
}

private object DeviceHarnessPlugin : DuskPlugin<String, DeviceHarnessService> {
    override val key: ServiceKey<DeviceHarnessService> = ServiceKey("device.harness")
    override fun freeze(configuration: String): String = configuration
    override suspend fun create(context: DuskContext, configuration: String): ResourceBinding<DeviceHarnessService> =
        ResourceBinding(DeviceHarnessService(configuration))
}

private class DeviceDebug(
    val host: DuskHost,
    val runtime: DuskRuntime,
    val debug: DuskDebug,
    val network: DuskNetwork,
)

private fun devicePlan(id: String): PluginPlan = PluginPlan().apply { install(DeviceHarnessPlugin, id) }

class M8DeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private fun log(text: String) = Log.i("DuskM8", text)

    private suspend fun waitUntil(timeoutMillis: Long, condition: suspend () -> Boolean): Boolean =
        withTimeoutOrNull(timeoutMillis) {
            while (!condition()) delay(50)
            true
        } == true

    private suspend fun startDebug(
        baseUrl: String = "http://10.0.2.2:18891",
        storage: StorageRuntime? = null,
        registry: DatabaseRegistry? = null,
        di: DuskDI? = null,
        flags: FeatureFlags? = null,
        installNetworkFirst: Boolean = false,
        recordCapacity: Int = 10,
        allowedBaseUrls: Set<String> = setOf("http://10.0.2.2:18891", "http://10.0.2.2:18892"),
    ): DeviceDebug = withContext(Dispatchers.IO) {
        val hooks = DuskNetworkDebugHooks()
        val host = DuskHost(ProcessRole.MAIN)
        val holder = arrayOfNulls<DuskDebug>(1)
        val builder = NetworkBuilder(NetworkConfiguration(
            baseUrl = baseUrl,
            allowInsecureHttp = true,
            clientFactory = DuskDebugBaseUrlCallFactory({ holder[0]?.baseUrl?.value }, baseUrl),
        ))
        builder.observerFactory = hooks.observerFactory
        val config = DebugConfig(
            enabled = true,
            build = DebugBuild.DEBUG,
            networkHooks = hooks,
            storage = storage,
            databaseRegistry = registry,
            di = di,
            flags = flags,
            host = host,
            recordCapacity = recordCapacity,
            allowedBaseUrls = allowedBaseUrls,
        )
        val plan = PluginPlan().apply {
            if (installNetworkFirst) {
                install(Network, builder.build())
                install(DebugPlugin, config)
            } else {
                install(DebugPlugin, config)
                install(Network, builder.build())
            }
        }
        val runtime = host.initialize(DuskEnvironment(closeTimeoutMillis = 2_000L), plan)
        val debug = runtime.service(DebugPlugin.key).debug
        holder[0] = debug
        DeviceDebug(host, runtime, debug, runtime.service(Network.key))
    }

    @Test fun harnessAndFakes(): Unit = runBlocking {
        val one = DuskTestHarness.create(devicePlan("one"))
        val two = DuskTestHarness.create(devicePlan("two"))
        try {
            check(one.runtime.service(DeviceHarnessPlugin.key).id == "one")
            check(two.runtime.service(DeviceHarnessPlugin.key).id == "two")
            one.keyValueStore.put("shared", "one")
            two.keyValueStore.put("shared", "two")
            check(one.keyValueStore.get("shared") == "one" && two.keyValueStore.get("shared") == "two")
            one.di.put(BindingKey<String>("sample"), "one")
            check(two.di.snapshot().isEmpty())
            one.clock.advanceBy(250)
            check(one.clock.millis.value == 250L && two.clock.millis.value == 0L)
            check(two.networkMonitor.isConnected.value == null)
            two.networkMonitor.start()
            two.networkMonitor.setConnected(false)
            check(two.networkMonitor.isConnected.value == false)
            two.networkMonitor.setConnected(true)
            check(two.networkMonitor.isConnected.value == true)

            val observed = mutableListOf<String?>()
            coroutineScope {
                val observer = launch(start = CoroutineStart.UNDISPATCHED) {
                    one.keyValueStore.observe("shared").take(3).toList(observed)
                }
                one.keyValueStore.put("shared", "changed")
                kotlinx.coroutines.yield()
                one.keyValueStore.remove("shared")
                withTimeout(2_000) { observer.join() }
            }
            check(observed == listOf("one", "changed", null)) { observed.toString() }

            val pending = async { one.permissions.requestAwait(listOf(Permission.CAMERA)) }
            check(waitUntil(2_000) { one.permissions.pendingCount == 1 })
            one.permissions.completePending()
            check(pending.await()[Permission.CAMERA] == PermissionStatus.GRANTED)
            val cancelled = launch { one.permissions.requestAwait(listOf(Permission.MICROPHONE)) }
            check(waitUntil(2_000) { one.permissions.pendingCount == 1 })
            cancelled.cancel()
            cancelled.join()
            check(one.permissions.pendingCount == 0)

            val recorder = DuskEventRecorder<String>()
            recorder.record("a")
            recorder.record("b")
            check(recorder.awaitCount(2, 1_000) == listOf("a", "b"))
            recorder.assertSequence(listOf("a", "b"))
            val timedOut = runCatching { recorder.awaitCount(3, 50) }.exceptionOrNull()
            check(timedOut is kotlinx.coroutines.TimeoutCancellationException)
            recorder.clear()
            check(recorder.snapshot().isEmpty())

            val oldRuntime = one.runtime
            one.reset()
            check(one.runtime !== oldRuntime)
            check(one.clock.millis.value == 0L && one.keyValueStore.get("shared") == null && one.di.snapshot().isEmpty())
            val leaked = one.scope.launch { while (true) delay(100) }
            one.close()
            one.close()
            two.close()
            check(leaked.isCancelled)
            check(oldRuntime.snapshot().phase == io.github.asasa868.dusk.core.DuskPhase.CLOSED)
            log("DuskM8 harness dual=true reset=true closes=2 residual=0")
            log("DuskM8 fakes clock=250 net=online permission=cancelled storeObserved=3")
        } finally {
            one.close()
            two.close()
        }
    }

    @Test fun debugNetworkControlPanel(): Unit = runBlocking {
        val di = DuskDI()
        di.put(BindingKey<String>("api", "root", "device"), "bound")
        val flags = FeatureFlags(FeatureFlagSource { emptyMap() }, builtIn = mapOf("alpha" to "1"))
        val main = startDebug(di = di, flags = flags)
        try {
            check(main.debug.available && main.debug.captureActive && !main.debug.lateInstall)
            main.network.get("/fixture/debug/text?token=android-query-secret", JsonElement.serializer()) {
                header("Authorization", "Bearer android-token")
                header("X-Api-Key", "android-key")
            }
            runCatching { main.network.get("/fixture/debug/large", JsonElement.serializer()) }
            runCatching { main.network.get("/fixture/debug/binary", JsonElement.serializer()) }
            runCatching { main.network.get("/fixture/debug/events", JsonElement.serializer()) }
            runCatching {
                main.network.get("/fixture/debug/compressed", JsonElement.serializer()) {
                    header("Accept-Encoding", "identity")
                }
            }
            check(waitUntil(6_000) { main.debug.records().value.size >= 5 }) { main.debug.records().value.toString() }
            val records = main.debug.records().value
            val text = records.first { it.bodyKind == "text" }
            check(text.status == 200 && text.url.contains("token=***") && !text.url.contains("android-query-secret"))
            check(text.requestHeaders.entries.first { it.key.equals("Authorization", true) }.value == listOf("***"))
            check(text.requestHeaders.entries.first { it.key.equals("X-Api-Key", true) }.value == listOf("***"))
            val preview = text.preview.orEmpty()
            check(preview.contains("\"token\":\"***\"") && preview.contains("\"password\":\"***\""))
            check(!preview.contains("fixture-token-value") && !preview.contains("fixture-password-value"))
            val responseCookie = text.responseHeaders.entries.firstOrNull { it.key.equals("Set-Cookie", true) }
            if (responseCookie != null) check(responseCookie.value == listOf("***"))
            val kinds = records.map { it.bodyKind }.toSet()
            check("over_limit" in kinds && "binary" in kinds && "event_stream" in kinds && "compressed" in kinds) { kinds.toString() }
            check(records.filter { it.bodyKind != "text" }.all { it.preview == null })

            check(main.debug.setBaseUrl("https://evil.test") is Outcome.Failure)
            check(main.debug.setBaseUrl("http://10.0.2.2:18892/path?x=1") is Outcome.Failure)
            check(main.debug.setBaseUrl("http://10.0.2.2:18892").let { it is Outcome.Value })
            val hostBody = main.network.get("/fixture/debug/host", JsonElement.serializer()).jsonObject
            check(hostBody.getValue("port").jsonPrimitive.int == 18892) { hostBody.toString() }
            main.debug.clearBaseUrl()
            val original = main.network.get("/fixture/debug/host", JsonElement.serializer()).jsonObject
            check(original.getValue("port").jsonPrimitive.int == 18891)
            main.debug.overrideFlag("alpha", "2")
            check(flags.string("alpha") == "2" && main.debug.flagOverrides() == mapOf("alpha" to "2"))
            main.debug.overrideFlag("alpha", null)
            check(flags.string("alpha") == "1" && main.debug.flagOverrides().isEmpty())
            check(main.debug.diBindings().single().name == "api")
            val snapshot = checkNotNull(main.debug.initializationSnapshot())
            check(snapshot.entries.any { it.key == "debug" && it.state == PluginInstallState.INSTALLED })
            main.debug.clearRecords()
            check(main.debug.records().value.isEmpty())
        } finally {
            main.host.close()
        }

        val small = startDebug(recordCapacity = 2)
        try {
            repeat(3) { index -> small.network.get("/fixture/debug/text?n=$index", JsonElement.serializer()) }
            check(waitUntil(6_000) { small.debug.records().value.lastOrNull()?.id == 3L })
            check(small.debug.records().value.map { it.id } == listOf(2L, 3L))
        } finally {
            small.host.close()
        }

        val late = startDebug(installNetworkFirst = true)
        try {
            check(late.debug.lateInstall && !late.debug.captureActive)
            late.debug.captureActive = true
            check(!late.debug.captureActive)
            runCatching { late.network.get("/fixture/debug/text", JsonElement.serializer()) }
            delay(200)
            check(late.debug.records().value.isEmpty())
        } finally {
            late.host.close()
        }

        M8DebugActivity.reset()
        val activity = instrumentation.startActivitySync(
            Intent(app, M8DebugActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        try {
            check(waitUntil(15_000) { M8DebugActivity.mounted }) { "调试面板未挂载" }
            delay(700)
            val bitmap = instrumentation.uiAutomation.takeScreenshot()
            val image = File(app.filesDir, "m8-panel.png")
            if (bitmap != null) {
                FileOutputStream(image).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            check(bitmap != null && image.length() > 0) { "调试面板截图失败" }
            log("DuskM8 panel mounted=true image=" + image.length())
        } finally {
            activity.finish()
        }
        log("DuskM8 device network kinds=" + listOf("text", "over_limit", "binary", "event_stream", "compressed").joinToString(",") +
            " baseUrl=18892 late=blocked ring=2")
    }

    @Test fun localDataAndReleaseDisabled(): Unit = runBlocking {
        val suffix = System.nanoTime().toString()
        val storage = StorageRuntime(androidStorage(app))
        val storeName = "m8store_" + suffix.takeLast(6)
        val store = storage.store(storeName)
        store.writeAll(mapOf(
            "auth_token" to "device-secret-token",
            "profile" to "visible",
            "blob" to "a\u0000b",
        ))
        val registry = DatabaseRegistry()
        val dbName = "m8-" + suffix + ".db"
        registry.register(dbName) {
            RoomHandle(Room.databaseBuilder(app, M8Database::class.java, dbName).build())
        }
        val opened = registry.open(dbName)
        check(opened is Outcome.Value) { opened.toString() }
        val handle = opened.value as RoomHandle<*>
        val db = handle.database.openHelper.writableDatabase
        db.beginTransaction()
        try {
            for (index in 1..505) {
                db.execSQL(
                    "INSERT INTO m8_users(id,email,avatar,note) VALUES(?,?,?,?)",
                    arrayOf(index, "mail$index@device.test", byteArrayOf(1, 2, 3, 4), "note-$index"),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        val debugHost = startDebug(storage = storage, registry = registry)
        try {
            val debug = debugHost.debug
            check(storeName in debug.dataStoreNames())
            val entries = debug.dataStoreEntries(storeName).associateBy { it.key }
            check(entries.getValue("auth_token").masked && entries.getValue("auth_token").value == "***")
            check(entries.getValue("profile").value == "visible")
            check(entries.getValue("blob").binary && entries.getValue("blob").value == null)
            check(dbName in debug.roomDatabaseNames())
            check(debug.roomTables(dbName) == listOf("m8_users"))
            check(debug.rows(dbName, "sqlite_sequence").isEmpty())
            check(debug.rows(dbName, "android_metadata").isEmpty())
            check(debug.rows(dbName, "missing").isEmpty())
            val rows = debug.rows(dbName, "m8_users", 1000)
            check(rows.size == 500 && rows.size <= 500)
            check(rows.any { "email" in it.maskedColumns && "avatar" in it.binaryColumns })
            val first = rows.first()
            check(first.values.first() == "1")
            val emailIndex = first.columns.indexOf("email")
            val avatarIndex = first.columns.indexOf("avatar")
            check(first.values[emailIndex] == "***")
            check(first.values[avatarIndex] == "<binary:4 bytes>")
            check(first.values[first.columns.indexOf("note")] == "note-1")
            check(rows.none { row -> row.values.any { it?.contains("@device.test") == true } })
            check(debug.rows(dbName, "m8_users", 2).size == 2)
            val export = debug.exportDiagnostics()
            check(export.contains("dataStores=$storeName:3"))
            check(export.contains("databases=$dbName:1"))
            check(export.contains("network.records=0"))
            listOf("device-secret-token", "visible", "mail1@device.test", "note-1", "auth_token").forEach { secret ->
                check(!export.contains(secret)) { "导出泄漏 $secret" }
            }
        } finally {
            debugHost.host.close()
        }

        val releaseHost = DuskHost(ProcessRole.MAIN)
        val releaseConfig = DebugConfig(
            enabled = true,
            build = DebugBuild.RELEASE,
            storage = storage,
            databaseRegistry = registry,
            host = releaseHost,
        )
        val releaseRuntime = releaseHost.initialize(
            DuskEnvironment(closeTimeoutMillis = 2_000L),
            PluginPlan().apply { install(DebugPlugin, releaseConfig) },
        )
        try {
            val debug = releaseRuntime.service(DebugPlugin.key).debug
            check(!debug.available)
            debug.captureActive = true
            check(!debug.captureActive)
            check(debug.setBaseUrl("http://10.0.2.2:18891") is Outcome.Unsupported)
            debug.overrideFlag("alpha", "2")
            check(debug.flagOverrides().isEmpty())
            check(debug.dataStoreNames().isEmpty())
            check(debug.dataStoreEntries(storeName).isEmpty())
            check(debug.roomDatabaseNames().isEmpty())
            check(debug.rows(dbName, "m8_users").isEmpty())
            val export = debug.exportDiagnostics()
            check(export.contains("enabled=false") && export.contains("network.records=0"))
            check(!export.contains("device-secret-token") && !export.contains("device.test"))
        } finally {
            releaseHost.close()
            storage.close()
            registry.close()
            app.deleteDatabase(dbName)
        }
        log("DuskM8 local rows=500 masked=true binary=true exportClean=true releaseDisabled=true")
    }
}
