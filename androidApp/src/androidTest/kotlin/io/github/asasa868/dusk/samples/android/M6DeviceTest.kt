/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:32"
 * @version 0.1.0-alpha01
 * @description 用实际应用包和宿主权限验证后台任务、更新及分享。
 */
package io.github.asasa868.dusk.samples.android

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import io.github.asasa868.dusk.work.operation.*
import io.github.asasa868.dusk.work.download.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import android.os.Build
import android.util.Log
import android.system.Os
import androidx.test.platform.app.InstrumentationRegistry
import io.github.asasa868.dusk.notification.channel.*
import io.github.asasa868.dusk.network.transfer.Progress
import io.github.asasa868.dusk.share.file.*
import io.github.asasa868.dusk.update.DuskUpdate
import io.github.asasa868.dusk.update.source.*
import io.github.asasa868.dusk.work.notification.*
import io.github.asasa868.dusk.work.runtime.*
import io.github.asasa868.dusk.storage.plugin.*
import java.io.File
import java.security.MessageDigest
import org.junit.Test

class M6DeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val access = AndroidFileAccess("test", app.contentResolver)
    private fun log(text: String) = Log.i("DuskM6", text)
    @Test fun channelsAndProgress() = runBlocking {
        val channels = notificationChannels(app)
        val defaults = channels.ensureDefaults()
        if (Build.VERSION.SDK_INT >= 26) {
            check(defaults.size == 4 && defaults.values.all { it is Outcome.Value })
            val channel = checkNotNull(channels.find("download"))
            check(channel.group == "dusk")
            check(channels.ensure(ChannelSpec("download", "下载", 4)) == Outcome.Value(ChannelOutcome.IMPORTANCE_DIFFERS))
            check(channel == channels.find("download"))
            check(channels.createGroup("test", "测试") is Outcome.Value)
            check(channels.deleteGroup("test") is Outcome.Value)
        } else check(defaults.values.all { it is Outcome.Unsupported })
        val display = DuskWorkNotifications(app)
        val result = display.show("m6", Progress(1, 2))
        if (Build.VERSION.SDK_INT >= 33) check(result is Outcome.Failure && result.failure.code == "notification_denied")
        else check(result is Outcome.Value)
        log("channels=" + defaults.size + " progress=" + result)
        display.cancel("m6")
    }
    @Test fun verifyAndReject() = runBlocking {
        val root = app.cacheDir.resolve("update").apply { mkdirs() }
        val apk = File(app.applicationInfo.sourceDir).copyTo(root.resolve("test.apk"), overwrite = true)
        try {
            val hash = MessageDigest.getInstance("SHA-256")
            apk.inputStream().use { stream ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    hash.update(buf, 0, n)
                }
            }
            val info = DuskUpdateInfo("android", 1, "local", apk.length(), hash.digest().toHexString(), app.packageName)
            val ref = access.directory(apk)
            val updater = DuskUpdate({ Outcome.Value(ref) }, app).updater { info }
            check(updater.check() == Outcome.Value(info) && updater.download(info) == Outcome.Value(ref))
            for ((bad, code) in listOf(info.copy(sha256 = "a".repeat(64)) to "invalid_digest",
                info.copy(packageName = "wrong") to "invalid_package", info.copy(versionCode = 2) to "invalid_version")) {
                check((updater.verify(ref, bad) as Outcome.Failure).failure.code == code)
            }
            val verified = (updater.verify(ref, info) as Outcome.Value).value
            if (Build.VERSION.SDK_INT >= 26) check((updater.install(verified) as Outcome.Failure).failure.code == "install_denied")
            apk.appendBytes(byteArrayOf(1))
            check((updater.install(verified) as Outcome.Failure).failure.code == "invalid_length")
            log("digest package version permission recheck passed")
        } finally { apk.delete() }
        Unit
    }
    @Test fun grantAndRevoke() = runBlocking {
        val share = DuskShare(app)
        val dir = app.cacheDir.resolve("share").apply { mkdirs() }
        val file = dir.resolve("a.txt").apply { writeText("测试") }
        val outside = app.cacheDir.resolve("outside.txt").apply { writeText("越界") }
        val link = dir.resolve("link-" + System.nanoTime())
        try {
            Os.symlink(outside.path, link.path)
            for (item in listOf(dir, dir.resolve("missing"), outside, link)) {
                check(share.send(listOf(access.directory(item)), "text/plain") is Outcome.Failure)
            }
            val result = share.send(listOf(access.directory(file)), "text/plain", "验证")
            check(result is Outcome.Value && share.revoke(result.value) is Outcome.Value)
            log("share denied escape and revoked")
        } finally { link.delete(); file.delete(); outside.delete() }
        Unit
    }
    @Test fun persistence() = runBlocking {
        val storage = StorageRuntime(androidStorage(app))
        val store = storage.store("m6")
        val stage = InstrumentationRegistry.getArguments().getString("stage") ?: "both"
        val online = MutableStateFlow<Boolean?>(stage == "restore")
        val runtime = DuskWorkRuntime(WorkConfig(store, online, app), this)
        val work = runtime.work
        val req = DuskOperationRequest("dedup", "sync", "persisted")
        try {
            if (stage != "restore") {
                val id = work.enqueueOperation(req)
                check(id is Outcome.Value && id == work.enqueueOperation(req))
                check(work.pendingOperations.first().single().id == id.value)
                log("offline id=" + id.value)
            }
            if (stage != "save") {
                val id = work.pendingOperations.first().single().id
                var count = 0
                work.registerHandler("sync") { count++; it == req }
                online.value = true
                withTimeout(60000) { work.observe(id).first { it == WorkState.SUCCEEDED } }
                check(work.pendingOperations.first().isEmpty() && count == 1)
                log("restored id=$id count=$count")
            }
        } finally { runtime.close(); storage.close() }
        Unit
    }
}
