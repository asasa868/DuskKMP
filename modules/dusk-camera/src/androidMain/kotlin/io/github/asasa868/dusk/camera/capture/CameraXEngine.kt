/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 按拍摄模式绑定用例，低版本使用专属文件，取消时回收输出。
 */
package io.github.asasa868.dusk.camera.capture

import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.concurrent.futures.await
import androidx.core.content.*
import androidx.lifecycle.LifecycleOwner
import io.github.asasa868.dusk.camera.config.*
import io.github.asasa868.dusk.camera.analyzer.*
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.AndroidFileAccess
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

public class CaptureProvider : FileProvider()
internal actual fun createEngine(config: DuskCameraConfig): DuskCameraEngine = CameraXDuskCameraEngine(config)
internal fun lensSelector(lens: DuskLens): CameraSelector = if (lens == DuskLens.BACK) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
internal class CameraXDuskCameraEngine(config: DuskCameraConfig) : DuskCameraEngine() {
    private var view: PreviewView? = null
    private lateinit var owner: LifecycleOwner
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var lens = config.lens
    private val preview = Preview.Builder().build()
    private val image = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    private val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
    private val video = VideoCapture.withOutput(Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.SD,
        FallbackStrategy.higherQualityOrLowerThan(Quality.SD))).build())
    private val executor = Executors.newSingleThreadExecutor()
    private val context get() = checkNotNull(view).context.applicationContext
    private val main get() = ContextCompat.getMainExecutor(context)
    private var recording: Recording? = null
    private var final = CompletableDeferred<DuskCaptureResult.Video>()
    fun attach(target: PreviewView, lifecycle: LifecycleOwner) {
        view = target
        owner = lifecycle
        preview.setSurfaceProvider(target.surfaceProvider)
    }
    fun detach(target: PreviewView) {
        if (target !== view) return
        stop()
        preview.setSurfaceProvider(null)
        view = null
    }
    override suspend fun start() {
        provider = ProcessCameraProvider.getInstance(context).await()
        analysis.setAnalyzer(executor) { proxy ->
            try {
                if (frames.analyzer != null) {
                    val planes = proxy.planes.map { p ->
                        val buffer = p.buffer.duplicate()
                        DuskYuvPacker.Plane(ByteArray(buffer.remaining()).also { buffer.get(it) }, p.rowStride,p.pixelStride)
                    }
                    frames.offer(DuskFrame(DuskYuvPacker.pack(proxy.width,proxy.height,planes),proxy.width,proxy.height,
                        FrameFormat.I420,proxy.imageInfo.rotationDegrees))
                }
            } finally { proxy.close() }
        }
        bind(false)
    }
    private fun bind(movie: Boolean) {
        val source = checkNotNull(provider)
        val selector = lensSelector(lens)
        if (!source.hasCamera(selector)) throw DuskCameraException(DuskCameraError.UNAVAILABLE)
        source.unbind(preview, analysis, image, video)
        val capture = if (movie) video else image
        camera = try { source.bindToLifecycle(owner,selector,preview,capture,analysis) }
        catch (_: IllegalArgumentException) { source.bindToLifecycle(owner,selector,preview,capture) }
        camera?.cameraInfo?.cameraState?.observe(owner) { state ->
            state.error?.let { failed(if (it.code == CameraState.ERROR_CAMERA_IN_USE || it.code == CameraState.ERROR_MAX_CAMERAS_IN_USE)
                DuskCameraError.BUSY else DuskCameraError.UNAVAILABLE) }
        }
    }
    override suspend fun lens(value: DuskLens): Outcome<Unit> {
        if (provider?.hasCamera(lensSelector(value)) != true) return unavailable("lens")
        val before = lens
        lens = value
        try { bind(false) } catch (e: Exception) { lens = before; bind(false); throw e }
        return Outcome.Value(Unit)
    }
    override suspend fun flash(value: DuskFlashMode): Outcome<Unit> {
        if (camera?.cameraInfo?.hasFlashUnit() != true) return unavailable("flash")
        image.flashMode = when (value) {
            DuskFlashMode.ON -> ImageCapture.FLASH_MODE_ON
            DuskFlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
            DuskFlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
        }
        return Outcome.Value(Unit)
    }
    override suspend fun zoom(value: Float): Outcome<Unit> {
        val bounds = camera?.cameraInfo?.zoomState?.value ?: return unavailable("zoom")
        if (bounds.maxZoomRatio == bounds.minZoomRatio || value !in bounds.minZoomRatio..bounds.maxZoomRatio) return unavailable("zoom")
        checkNotNull(camera).cameraControl.setZoomRatio(value).await()
        return Outcome.Value(Unit)
    }
    override suspend fun focus(x: Float,y: Float): Outcome<Unit> {
        val target = checkNotNull(view)
        val point = target.meteringPointFactory.createPoint(x * target.width, y * target.height)
        val action = FocusMeteringAction.Builder(point,FocusMeteringAction.FLAG_AF).build()
        if (camera?.cameraInfo?.isFocusMeteringSupported(action) != true) return unavailable("focus")
        val success = checkNotNull(camera).cameraControl.startFocusAndMetering(action).await().isFocusSuccessful
        return if (success) Outcome.Value(Unit) else Outcome.Failure(DuskFailure("未能合焦", "focus"))
    }
    private inner class Target(movie: Boolean) {
        val app = context
        val resolver = app.contentResolver
        val name = "Dusk-" + java.util.UUID.randomUUID() + if (movie) ".mp4" else ".jpg"
        val file = if (Build.VERSION.SDK_INT < 29) File(File(app.filesDir,"dusk-capture").apply { mkdirs() },name) else null
        val collection = if (movie) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME,name)
            put(MediaStore.MediaColumns.MIME_TYPE,if (movie) "video/mp4" else "image/jpeg")
        }
        fun ref(uri: Uri?) = AndroidFileAccess("capture",resolver).selected(if (file != null)
            FileProvider.getUriForFile(app, app.packageName+".dusk.capture",file) else checkNotNull(uri))
        fun discard(uri: Uri?) {
            if (file != null) file.delete() else if (uri?.scheme == "content") resolver.delete(uri,null,null)
        }
    }
    override suspend fun photo(): DuskCaptureResult.Photo = suspendCancellableCoroutine { cont ->
        image.targetRotation = view?.display?.rotation ?: 0
        val out = Target(false)
        val options = out.file?.let { ImageCapture.OutputFileOptions.Builder(it) }
            ?: ImageCapture.OutputFileOptions.Builder(out.resolver,out.collection,out.values)
        image.takePicture(options.build(),main,object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                if (!cont.isActive) out.discard(result.savedUri)
                else cont.resume(DuskCaptureResult.Photo(out.ref(result.savedUri))) { _,_,_ -> out.discard(result.savedUri) }
            }
            override fun onError(exception: ImageCaptureException) { out.discard(null); cont.resumeWithException(exception) }
        })
    }
    @android.annotation.SuppressLint("MissingPermission")
    override suspend fun record(audio: Boolean): Outcome<Unit> {
        video.targetRotation = view?.display?.rotation ?: 0
        bind(true)
        val out = Target(true)
        val started = CompletableDeferred<Unit>()
        val result = CompletableDeferred<DuskCaptureResult.Video>()
        final = result
        val pending = if (out.file != null) video.output.prepareRecording(context, FileOutputOptions.Builder(out.file).build())
            else video.output.prepareRecording(context,MediaStoreOutputOptions.Builder(out.resolver,out.collection).setContentValues(out.values).build())
        try {
            recording = (if (audio) pending.withAudioEnabled() else pending).start(main) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> started.complete(Unit)
                    is VideoRecordEvent.Finalize -> {
                        val uri = event.outputResults.outputUri
                        if (event.hasError() || result.isCancelled) {
                            out.discard(uri)
                            val error = DuskCameraException(DuskCameraError.RECORDING)
                            started.completeExceptionally(error)
                            result.completeExceptionally(error)
                        } else result.complete(DuskCaptureResult.Video(out.ref(uri),event.recordingStats.recordedDurationNanos / 1000000))
                    }
                }
            }
            started.await()
            return Outcome.Value(Unit)
        } catch (e: Exception) { cancel(); if (provider != null) bind(false); throw e }
    }
    override suspend fun finish(): DuskCaptureResult.Video {
        recording?.stop()
        return try { final.await() } catch (e: Exception) { final.cancel(); throw e }
        finally { recording = null; if (provider != null) bind(false) }
    }
    override fun cancel() { final.cancel(); recording?.close(); recording = null }
    override fun stop() {
        cancel()
        analysis.clearAnalyzer()
        provider?.unbind(preview, image, analysis, video)
        camera = null
        provider = null
    }
    override fun release() { super.release(); executor.shutdown() }
}
