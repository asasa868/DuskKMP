/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 在设备端计数真实播放请求，核对相机与副本生命周期。
 */
package io.github.asasa868.dusk.samples.android

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.asasa868.dusk.camera.*
import io.github.asasa868.dusk.camera.config.*
import io.github.asasa868.dusk.camera.capture.*
import io.github.asasa868.dusk.camera.preview.*
import io.github.asasa868.dusk.media.*
import io.github.asasa868.dusk.media.player.*
import io.github.asasa868.dusk.media.config.*
import io.github.asasa868.dusk.media.image.*
import io.github.asasa868.dusk.media.session.*
import io.github.asasa868.dusk.media.ui.*
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.FileRef
import io.github.asasa868.dusk.core.system.*
import android.net.Uri
import android.util.Log
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import org.junit.*
import org.junit.Assert.*

class MediaDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val resolver = context.contentResolver
    private fun digest(file: FileRef) = resolver.openInputStream(file.requireHandle() as Uri)!!.use {
        MessageDigest.getInstance("SHA-256").digest(it.readBytes()).joinToString("") { b -> "%02x".format(b) }
    }
    private fun <T> Outcome<T>.value(): T {
        assertTrue(toString(), this is Outcome.Value)
        return (this as Outcome.Value).value
    }
    @Test fun formatsCacheAndBackground() = runBlocking {
        val server = ServerSocket(0,10,java.net.InetAddress.getByName("127.0.0.1"))
        val requests = AtomicInteger()
        val worker = launch(Dispatchers.IO) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: java.net.SocketException) { break }
                socket.use {
                    val reader = it.getInputStream().bufferedReader()
                    val name = reader.readLine().split(' ')[1].substringAfterLast('/')
                    val headers = generateSequence { reader.readLine() }.takeWhile { line -> line.isNotBlank() }.toList()
                    check(headers.any { line -> line.equals("X-Dusk: fixture",true) })
                    val bytes = instrumentation.context.assets.open("m5/$name").use { data -> data.readBytes() }
                    requests.incrementAndGet()
                    val output = it.getOutputStream()
                    output.write("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    output.write(bytes)
                }
            }
        }
        try {
            ActivityScenario.launch(ProbeActivity::class.java).use { scenario ->
                val client = OkHttpClient()
                val player = withContext(Dispatchers.Main) { DuskMedia.createPlayer(DuskMediaConfig(transport = BorrowedOkHttp(client))) }
                val session = PlaybackSession()
                try {
                    scenario.onActivity { it.setContent { DuskPlayerSurface(player,Modifier.fillMaxSize()) } }
                    withContext(Dispatchers.Main) { session.attach(player).value() }
                    for (format in listOf("mp4","m3u8","mpd")) {
                        val before = requests.get()
                        var first = 0
                        repeat(2) { round ->
                            withContext(Dispatchers.Main) {
                                player.prepare(DuskMediaItem("http://127.0.0.1:${server.localPort}/clip.$format",mapOf("X-Dusk" to "fixture")))
                                player.play()
                            }
                            val result = withTimeout(30000) { player.state.first { it.state in listOf(DuskPlaybackState.ENDED,DuskPlaybackState.ERROR) } }
                            assertEquals(result.toString(),DuskPlaybackState.ENDED,result.state)
                            assertTrue(result.positionMs > 1000)
                            withContext(Dispatchers.Main) { player.stop() }
                            if (round == 0) first = requests.get() - before
                        }
                        val replay = requests.get() - before - first
                        Log.i("DuskM5","$format first=$first replay=$replay")
                        assertTrue(first > 0)
                        assertEquals(0,replay)
                    }
                    withContext(Dispatchers.Main) {
                        player.prepare(DuskMediaItem("http://127.0.0.1:${server.localPort}/clip.mp4",mapOf("X-Dusk" to "fixture")))
                        player.setSpeed(0.5f)
                        player.play()
                    }
                    withTimeout(10000) { player.state.first { it.playing } }
                    scenario.moveToState(Lifecycle.State.CREATED)
                    withTimeout(4000) { player.state.first { !it.playing && it.state == DuskPlaybackState.READY } }
                    scenario.moveToState(Lifecycle.State.RESUMED)
                    assertFalse(player.state.value.playing)
                    scenario.onActivity { it.setContent {} }
                    assertNotEquals(DuskPlaybackState.RELEASED,player.state.value.state)
                } finally {
                    withContext(Dispatchers.Main) { session.close(); player.release() }
                    assertFalse(client.dispatcher.executorService.isShutdown)
                    client.connectionPool.evictAll()
                    client.dispatcher.executorService.shutdown()
                }
            }
        } finally { server.close(); worker.join() }
    }
    @Test fun captureFramesAndCopies() = runBlocking {
        ActivityScenario.launch(ProbeActivity::class.java).use { scenario ->
            lateinit var activity: ProbeActivity
            lateinit var camera: DuskCamera
            val frames = AtomicInteger()
            scenario.onActivity {
                activity = it
                camera = DuskCameraProvider.create()
                camera.setFrameAnalyzer { frame ->
                    check(frame.bytes.size == frame.width * frame.height * 3 / 2)
                    check(frame.rotation in listOf(0,90,180,270))
                    if (frames.incrementAndGet() == 1) error("验证异常归还")
                }
                it.setContent { DuskCameraPreview(camera,Modifier.fillMaxSize()) }
            }
            instrumentation.waitForIdleSync()
            withContext(Dispatchers.Main) {
                try {
                    camera.startWithPermission(activity.permissions).value()
                    withTimeout(20000) { while (frames.get() < 3) delay(100) }
                    val front = camera.setLens(DuskLens.FRONT)
                    Log.i("DuskM5","front=$front frames=" + frames.get())
                    if (front is Outcome.Value) camera.setLens(DuskLens.BACK).value() else assertTrue(front is Outcome.Unsupported)
                    assertTrue(camera.focus(-1f,0f) is Outcome.Unsupported)
                    val photo = camera.takePhoto().value()
                    val before = digest(photo.file)
                    val rotated = DuskImages.rotateByExif(photo.file).value()
                    val webp = DuskImages.compress(photo.file,ImageOptions(256,85,ImageFormat.WEBP)).value()
                    assertNotEquals(photo.file.requireHandle(),rotated.requireHandle())
                    assertEquals(before,digest(photo.file))
                    assertTrue(digest(webp).isNotEmpty())
                    Log.i("DuskM5","photo=$before after=" + digest(photo.file) + " orientation=" + DuskImages.readExif(photo.file)?.orientation)
                    camera.startRecording().value()
                    delay(1800)
                    assertTrue(camera.durationMs.value > 500)
                    val movie = camera.stopRecording().value()
                    assertTrue(movie.durationMs > 0)
                    assertTrue(digest(movie.file).isNotEmpty())
                    camera.startRecording().value()
                    delay(500)
                    camera.stop()
                    assertEquals(DuskCameraState.IDLE,camera.state.value)
                    delay(800)
                } finally { camera.release() }
                assertEquals(DuskCameraState.CLOSED,camera.state.value)
            }
        }
    }
}
