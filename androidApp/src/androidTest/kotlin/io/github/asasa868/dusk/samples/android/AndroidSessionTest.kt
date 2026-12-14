/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 验证设备密钥库、独立密文、真实响应、重启清除和数据库升级。
 */
package io.github.asasa868.dusk.samples.android

import androidx.core.content.FileProvider
import io.github.asasa868.dusk.core.file.AndroidFileAccess
import io.github.asasa868.dusk.network.createPlatformHttpClient
import io.github.asasa868.dusk.network.http.HttpResult
import io.github.asasa868.dusk.network.transfer.*
import io.ktor.http.HttpMethod
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.session.cookie.*
import io.github.asasa868.dusk.storage.crypto.*
import io.github.asasa868.dusk.storage.plugin.*
import io.github.asasa868.dusk.storage.room.*
import kotlinx.coroutines.runBlocking
import okhttp3.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore

@RunWith(AndroidJUnit4::class)
class AndroidSessionTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun deviceCipherAndRestart() = runBlocking<Unit> {
        val base = "http://10.0.2.2:18891/fixture/session"
        val name = "device_" + System.nanoTime()
        val rawName = "secure_v1_session_$name"
        for (phase in 0..2) {
            val runtime = StorageRuntime(androidStorage(app))
            val service = DuskSession(SecureStores(runtime), AndroidKeys())
            try {
                val jar = (service.encrypted(name) as Outcome.Value).value
                val client = OkHttpClient.Builder().cookieJar(jar.cookieJar()).build()
                fun status(url: String) = client.newCall(Request.Builder().url(url).build()).execute().use { it.code }
                try {
                    if (phase == 0) {
                        assertEquals(401, status(base))
                        assertEquals(200, status("$base/start"))
                        assertTrue(jar.flush() is Outcome.Value)
                        assertTrue(KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias("dusk.v1.session_$name"))
                        val file = File(app.noBackupFilesDir, "dusk/$rawName.v1.preferences_pb")
                        assertTrue(file.length() > 0)
                        assertFalse(file.readBytes().decodeToString().contains("active"))
                        assertTrue(checkNotNull(runtime.store(rawName).get("cookies")).startsWith("1:"))
                    }
                    assertEquals(if (phase == 2) 401 else 200, status(base))
                    assertTrue(jar.loadForRequest("http://localhost:18891/fixture/session").isEmpty())
                    if (phase == 1) {
                        val raw = runtime.store(rawName)
                        raw.put("cookies", checkNotNull(raw.get("cookies")).dropLast(4))
                        assertTrue(jar.hydrate() is Outcome.Failure)
                        assertEquals(200, status(base))
                        assertTrue(jar.clear() is Outcome.Value)
                    }
                } finally {
                    client.connectionPool.evictAll()
                    client.dispatcher.executorService.shutdown()
                }
            } finally { service.close(); runtime.close() }
        }
    }

    @Test fun contentUriRoundTrip() = runBlocking<Unit> {
        val base = "http://10.0.2.2:18891/fixture/"
        val directory = File(app.cacheDir, "dusk-probe").apply { mkdirs() }
        val file = File(directory, "transfer.bin").apply { createNewFile() }
        val access = AndroidFileAccess("m2", app.contentResolver)
        val target = access.selected(FileProvider.getUriForFile(app, app.packageName + ".probe", file))
        val client = createPlatformHttpClient()
        val progress = mutableListOf<Progress>()
        try {
            val transfer = DuskFileTransfer(client, access, AndroidFiles(app.contentResolver)) { progress.add(it) }
            assertEquals(Outcome.Value(262144L), transfer.download(base + "file/test", target) { progress.add(it) })
            assertEquals(Progress(262144, 262144), progress.last())
            progress.clear()
            val request = io.github.asasa868.dusk.network.http.Request(base + "upload", HttpMethod.Post)
            assertEquals(HttpResult.Success(Unit), transfer.upload(target, request))
            assertEquals(Progress(262144, 262144), progress.last())
        } finally { client.close() }
    }

    @Test fun roomMigratesExistingRow() = runBlocking<Unit> {
        val name = "m2-" + System.nanoTime() + ".db"
        app.openOrCreateDatabase(name, 0, null).use { db ->
            db.execSQL("CREATE TABLE records (id INTEGER NOT NULL PRIMARY KEY)")
            db.execSQL("INSERT INTO records VALUES (7)")
            db.version = 1
        }
        val step = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) { db.execSQL("ALTER TABLE records ADD COLUMN tag TEXT") }
        }
        val registry = DatabaseRegistry()
        registry.register(name) {
            RoomHandle(configureRoom(Room.databaseBuilder(app, SessionDatabase::class.java, name), RoomOptions(2, listOf(step))).build())
        }
        try {
            val handle = (registry.open(name) as Outcome.Value).value as RoomHandle<*>
            assertSame(handle, (registry.open(name) as Outcome.Value).value)
            val db = handle.database.openHelper.writableDatabase
            assertEquals(2, db.version)
            db.query("SELECT id, tag FROM records").use {
                assertTrue(it.moveToFirst())
                assertEquals(7, it.getInt(0))
                assertTrue(it.isNull(1))
            }
        } finally { registry.close() }
    }
}
