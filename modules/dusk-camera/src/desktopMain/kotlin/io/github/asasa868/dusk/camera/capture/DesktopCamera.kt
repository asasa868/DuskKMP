/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 按本机设备采集原始帧并用本地编码器输出静音视频。
 */
package io.github.asasa868.dusk.camera.capture

import io.github.asasa868.dusk.camera.config.*
import io.github.asasa868.dusk.camera.analyzer.*
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.DesktopFileAccess
import androidx.compose.ui.graphics.*
import java.io.File
import java.awt.image.BufferedImage
import java.nio.ByteBuffer
import javax.imageio.ImageIO
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.bytedeco.javacv.*
import org.bytedeco.ffmpeg.global.avcodec

internal actual fun createEngine(config: DuskCameraConfig): DuskCameraEngine = DesktopCamera(config)
internal class DesktopCamera(private val config: DuskCameraConfig) : DuskCameraEngine() {
    override val directPermission = true
    private val files = DesktopFileAccess("capture")
    val preview = MutableStateFlow<ImageBitmap?>(null)
    private var task: Job? = null
    @Volatile private var last: BufferedImage? = null
    private var writer: FFmpegFrameRecorder? = null
    private var output: File? = null
    private var started = 0L
    override suspend fun start() {
        val ready = CompletableDeferred<Unit>()
        task = CoroutineScope(Dispatchers.IO).launch {
            try {
                OpenCVFrameGrabber(0).use { grabber ->
                    grabber.imageWidth = config.width
                    grabber.imageHeight = config.height
                    grabber.start()
                    Java2DFrameConverter().use { converter ->
                        while (isActive) {
                            val frame = checkNotNull(grabber.grab())
                            val image = Java2DFrameConverter.cloneBufferedImage(converter.convert(frame))
                            last = image
                            preview.value = image.toComposeImageBitmap()
                            ready.complete(Unit)
                            synchronized(this@DesktopCamera) {
                                writer?.let { it.timestamp = (System.nanoTime() - started) / 1000; it.record(frame) }
                            }
                            if (frames.analyzer != null) {
                                val data = (frame.image[0] as ByteBuffer).duplicate()
                                val row = frame.imageWidth * 3
                                val bytes = ByteArray(row * frame.imageHeight)
                                repeat(frame.imageHeight) { y -> data.position(y * frame.imageStride); data.get(bytes,y * row,row) }
                                frames.offer(DuskFrame(bytes,frame.imageWidth,frame.imageHeight,FrameFormat.BGR,0))
                            }
                        }
                    }
                }
            } catch (e: Throwable) {
                val code = if (e is SecurityException) DuskCameraError.DENIED else DuskCameraError.UNAVAILABLE
                if (!ready.completeExceptionally(DuskCameraException(code)) && isActive) {
                    withContext(Dispatchers.Main) { cancelRecording(); failed(code) }
                }
            } finally { last = null; preview.value = null }
        }
        ready.await()
    }
    override suspend fun photo(): DuskCaptureResult.Photo = withContext(Dispatchers.IO) {
        val file = File.createTempFile("dusk-", ".jpg")
        try {
            check(ImageIO.write(checkNotNull(last),"jpeg",file))
            ensureActive()
            DuskCaptureResult.Photo(files.selected(file))
        } catch (e: Exception) { file.delete(); throw e }
    }
    override suspend fun record(audio: Boolean): Outcome<Unit> {
        if (audio) return unavailable("microphone")
        val frame = checkNotNull(last)
        synchronized(this) {
            val file = File.createTempFile("dusk-", ".mp4")
            output = file
            try {
                val encoder = FFmpegFrameRecorder(file,frame.width,frame.height)
                writer = encoder
                encoder.format = "mp4"
                encoder.videoCodec = avcodec.AV_CODEC_ID_MPEG4
                encoder.frameRate = 30.0
                encoder.start()
                started = System.nanoTime()
            } catch (e: Exception) { cancelRecording(); throw e }
        }
        return Outcome.Value(Unit)
    }
    override suspend fun finish(): DuskCaptureResult.Video = synchronized(this) {
        val file = checkNotNull(output)
        try {
            checkNotNull(writer).close()
            check(file.length() > 0)
            DuskCaptureResult.Video(files.selected(file),(System.nanoTime() - started) / 1000000)
        } catch (e: Exception) { file.delete(); throw e } finally { output = null; writer = null }
    }
    @Synchronized private fun cancelRecording() {
        try { writer?.close() } finally { writer = null; output?.delete(); output = null }
    }
    override fun cancel() = cancelRecording()
    override fun stop() { task?.cancel(); cancelRecording(); preview.value = null; last = null }
}
