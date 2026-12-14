/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 可选本机解码器和视频帧回调，缺少运行库时保留可观察错误。
 */
package io.github.asasa868.dusk.media.player

import io.github.asasa868.dusk.media.config.DuskMediaConfig
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.awt.image.BufferedImage
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.State
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.*
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.graphics.*

internal actual fun engine(config: DuskMediaConfig): DuskPlayerEngine = DesktopPlayer(config)
internal class DesktopPlayer(config: DuskMediaConfig) : DuskPlayerEngine {
    private val factory = runCatching { MediaPlayerFactory() }.getOrNull()
    private val native = factory?.mediaPlayers()?.newEmbeddedMediaPlayer()
    private val segments = Segments(File(config.cacheDir?.requireHandle() as File? ?: File(System.getProperty("java.io.tmpdir")), "dusk-media"), config.cacheBytes)
    val frame = MutableStateFlow<ImageBitmap?>(null)
    @Volatile var attached = false
    private var input: SegmentInput? = null
    private var prepared = false
    init {
        val callback = object : BufferFormatCallback {
            override fun getBufferFormat(width: Int, height: Int): BufferFormat = RV32BufferFormat(width, height)
            override fun allocatedBuffers(buffers: Array<out ByteBuffer>) = Unit
        }
        native?.videoSurface()?.set(factory!!.videoSurfaces().newVideoSurface(callback, { _, buffers, format ->
            if (attached) {
                val image = BufferedImage(format.width, format.height, BufferedImage.TYPE_INT_RGB)
                val pixels = (image.raster.dataBuffer as java.awt.image.DataBufferInt).data
                buffers[0].duplicate().order(ByteOrder.nativeOrder()).asIntBuffer().get(pixels)
                frame.value = image.toComposeImageBitmap()
            }
        }, true))
    }
    private fun player() = native ?: throw DuskMediaException(DuskMediaError.UNAVAILABLE)
    override fun prepare(item: DuskMediaItem) {
        val media = player().media()
        val remote = item.url.startsWith("https://") || item.url.startsWith("http://")
        val manifest = item.url.substringBefore('?').let { it.endsWith(".m3u8") || it.endsWith(".mpd") }
        prepared = if (remote && !manifest) {
            input = SegmentInput(segments, item)
            media.prepare(input!!)
        } else {
            if (item.headers.isNotEmpty()) throw DuskMediaException(DuskMediaError.HEADERS)
            media.prepare(item.url)
        }
        if (!prepared) throw DuskMediaException(DuskMediaError.FORMAT)
    }
    override fun play() { player().controls().play() }
    override fun pause() { player().controls().setPause(true) }
    override fun seekTo(ms: Long) { player().controls().setTime(ms) }
    override fun setSpeed(rate: Float) { check(player().controls().setRate(rate)) }
    override fun stop() { native?.controls()?.stop(); prepared = false; input = null; frame.value = null }
    override fun release() { native?.release(); factory?.release(); frame.value = null; input = null }
    override fun snapshot(): DuskPlaybackSnapshot {
        val status = player().status()
        val stage = when (status.state()) {
            State.OPENING, State.BUFFERING -> DuskPlaybackState.BUFFERING
            State.ENDED -> DuskPlaybackState.ENDED
            State.ERROR -> DuskPlaybackState.ERROR
            else -> if (prepared) DuskPlaybackState.READY else DuskPlaybackState.IDLE
        }
        return DuskPlaybackSnapshot(stage, status.time().coerceAtLeast(0), status.length().takeIf { it > 0 },
            status.rate(), status.isPlaying, DuskMediaError.DECODE.takeIf { stage == DuskPlaybackState.ERROR })
    }
}
