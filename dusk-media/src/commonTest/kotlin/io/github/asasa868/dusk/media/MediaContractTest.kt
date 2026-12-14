/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 验证控制状态、输入拒绝、策略与副本格式契约。
 */
package io.github.asasa868.dusk.media

import io.github.asasa868.dusk.media.player.*
import io.github.asasa868.dusk.media.audio.*
import io.github.asasa868.dusk.media.config.*
import io.github.asasa868.dusk.media.session.*
import io.github.asasa868.dusk.media.image.*
import io.github.asasa868.dusk.core.Outcome
import kotlinx.coroutines.test.*
import kotlin.test.*

private class Playback : DuskPlayerEngine {
    var value = DuskPlaybackSnapshot()
    override fun prepare(item: DuskMediaItem) { value = value.copy(state = DuskPlaybackState.BUFFERING) }
    override fun play() { value = value.copy(state = DuskPlaybackState.READY,playing = true) }
    override fun pause() { value = value.copy(playing = false) }
    override fun seekTo(ms: Long) { value = value.copy(positionMs = ms) }
    override fun setSpeed(rate: Float) { value = value.copy(speed = rate) }
    override fun stop() { value = DuskPlaybackSnapshot() }
    override fun release() { stop() }
    override fun snapshot() = value
}
class MediaContractTest {
    @Test fun playback() = runTest {
        val backend = Playback()
        val p = DuskPlayer(backend,AudioPolicy(),StandardTestDispatcher(testScheduler))
        try {
            p.prepare(DuskMediaItem("clip"))
            assertEquals(DuskPlaybackState.BUFFERING,p.state.value.state)
            p.play(); p.seekTo(450); p.setSpeed(1.5f)
            assertEquals(DuskPlaybackSnapshot(DuskPlaybackState.READY,450,null,1.5f,true),p.state.value)
            p.pause()
            assertFalse(p.state.value.playing)
            backend.value = backend.value.copy(state = DuskPlaybackState.ENDED)
            testScheduler.advanceTimeBy(200)
            assertEquals(DuskPlaybackState.ENDED,p.state.value.state)
            p.stop()
            assertEquals(DuskPlaybackState.IDLE,p.state.value.state)
        } finally { p.release() }
        assertEquals(DuskMediaError.RELEASED,assertFailsWith<DuskMediaException> { p.play() }.error)
    }
    @Test fun headers() {
        assertFailsWith<IllegalArgumentException> { DuskMediaConfig(cacheBytes = -1) }
        assertFailsWith<IllegalArgumentException> { DuskMediaItem("clip",mapOf("X" to "a\nb")) }
        assertFailsWith<IllegalArgumentException> { DuskMediaItem("clip",mapOf("Range" to "x")) }
        assertFalse(DuskMediaItem("clip",mapOf("X" to "private")).toString().contains("private"))
    }
    @Test fun policies() {
        val policy = AudioPolicy(false,true,false)
        assertTrue(policy.pauses(AudioEvent.UNPLUG))
        assertFalse(policy.pauses(AudioEvent.LOST_FOCUS))
        assertFalse(policy.pauses(AudioEvent.BACKGROUND))
    }
    @Test fun viewOwnership() {
        val backend = Playback()
        val p = DuskPlayer(backend,AudioPolicy(),StandardTestDispatcher())
        var calls = 0
        p.cleanup.add { calls++ }
        p.release(); p.release()
        assertEquals(1,calls)
        assertTrue(p.cleanup.isEmpty())
    }
    @Test fun closedSession() = runTest {
        val p = DuskPlayer(Playback(),AudioPolicy(),StandardTestDispatcher(testScheduler))
        p.release()
        val session = PlaybackSession()
        assertIs<Outcome.Failure>(session.attach(p))
        session.close(); session.close()
    }
    @Test fun signatures() {
        assertEquals(2048 to 1024,ImageOptions().resize(4096,2048))
        assertEquals(85,ImageOptions().quality)
        assertTrue(ImageFormat.JPEG.matches(byteArrayOf(-1,-40,-1)))
        assertTrue(ImageFormat.WEBP.matches("RIFF1234WEBP".encodeToByteArray()))
        assertFalse(ImageFormat.WEBP.matches(byteArrayOf(-1,-40,-1)))
    }
}
