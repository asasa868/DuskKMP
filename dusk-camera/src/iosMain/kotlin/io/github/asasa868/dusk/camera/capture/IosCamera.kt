/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:06"
 * @version 0.1.0-alpha01
 * @description 管理系统采集会话，麦克风只在单独授权后接入，取消时移除临时文件。
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.camera.capture

import io.github.asasa868.dusk.camera.analyzer.*
import io.github.asasa868.dusk.camera.config.*
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.IosFileAccess
import kotlinx.cinterop.*
import kotlinx.coroutines.*
import platform.AVFoundation.*
import platform.CoreGraphics.*
import platform.CoreMedia.*
import platform.CoreVideo.*
import platform.Foundation.*
import platform.UIKit.*
import platform.darwin.NSObject
import platform.darwin.dispatch_queue_create

internal actual fun createEngine(config: DuskCameraConfig): DuskCameraEngine = IosCamera(config)

private fun destination(extension: String) = NSURL.fileURLWithPath(NSTemporaryDirectory() + NSUUID().UUIDString + extension)
private fun NSURL.discard() { NSFileManager.defaultManager.removeItemAtURL(this, null) }

private class PhotoReceiver : NSObject(), AVCapturePhotoCaptureDelegateProtocol {
    val result = CompletableDeferred<NSData>()
    override fun captureOutput(output: AVCapturePhotoOutput, didFinishProcessingPhoto: AVCapturePhoto, error: NSError?) {
        val data = if (error == null) didFinishProcessingPhoto.fileDataRepresentation() else null
        if (data == null) result.completeExceptionally(DuskCameraException(DuskCameraError.CAPTURE))
        else result.complete(data)
    }
}

private class MovieReceiver : NSObject(), AVCaptureFileOutputRecordingDelegateProtocol {
    val url = destination(".mov")
    val duration = CompletableDeferred<Long>()
    override fun captureOutput(output: AVCaptureFileOutput, didFinishRecordingToOutputFileAtURL: NSURL,
                               fromConnections: List<*>, error: NSError?) {
        val ms = (CMTimeGetSeconds(output.recordedDuration) * 1000).toLong()
        if (error != null || ms <= 0 || !duration.complete(ms)) {
            url.discard()
            duration.completeExceptionally(DuskCameraException(DuskCameraError.RECORDING))
        }
    }
}

private class FrameReceiver(val target: LatestFrame) : NSObject(), AVCaptureVideoDataOutputSampleBufferDelegateProtocol {
    override fun captureOutput(output: AVCaptureOutput, didOutputSampleBuffer: CMSampleBufferRef?,
                               fromConnection: AVCaptureConnection) {
        if (target.analyzer == null) return
        val buffer = CMSampleBufferGetImageBuffer(didOutputSampleBuffer) ?: return
        if (CVPixelBufferLockBaseAddress(buffer, kCVPixelBufferLock_ReadOnly) != 0) return
        try {
            val width = CVPixelBufferGetWidth(buffer).toInt()
            val height = CVPixelBufferGetHeight(buffer).toInt()
            val stride = CVPixelBufferGetBytesPerRow(buffer).toInt()
            val data = CVPixelBufferGetBaseAddress(buffer)?.reinterpret<ByteVar>() ?: return
            val bytes = ByteArray(width * height * 4)
            for (y in 0 until height) for (x in 0 until width) {
                val i = y * stride + x * 4
                val j = (y * width + x) * 4
                bytes[j] = data[i + 2]
                bytes[j + 1] = data[i + 1]
                bytes[j + 2] = data[i]
                bytes[j + 3] = data[i + 3]
            }
            target.offer(DuskFrame(bytes, width, height, FrameFormat.RGBA, 0))
        } finally { CVPixelBufferUnlockBaseAddress(buffer, kCVPixelBufferLock_ReadOnly) }
    }
}

internal class IosCamera(private val config: DuskCameraConfig) : DuskCameraEngine() {
    val session = AVCaptureSession()
    var preview: AVCaptureVideoPreviewLayer? = null
    private val files = IosFileAccess("camera")
    private val photos = AVCapturePhotoOutput()
    private val movies = AVCaptureMovieFileOutput()
    private val video = AVCaptureVideoDataOutput()
    private val receiver = FrameReceiver(frames)
    private val queue = dispatch_queue_create("dusk.frames", null)
    private var input: AVCaptureDeviceInput? = null
    private var microphone: AVCaptureDeviceInput? = null
    private var pending: PhotoReceiver? = null
    private var recording: MovieReceiver? = null
    private var mode = AVCaptureFlashModeOff

    private fun camera(lens: DuskLens): AVCaptureDeviceInput? {
        val position = if (lens == DuskLens.BACK) AVCaptureDevicePositionBack else AVCaptureDevicePositionFront
        val device = AVCaptureDevice.devicesWithMediaType(AVMediaTypeVideo).filterIsInstance<AVCaptureDevice>()
            .firstOrNull { it.position == position } ?: return null
        return AVCaptureDeviceInput.deviceInputWithDevice(device, null)
    }
    private inline fun configure(block: () -> Unit) {
        session.beginConfiguration()
        try { block() } finally { session.commitConfiguration() }
    }
    fun orient() {
        val direction = when (UIDevice.currentDevice.orientation) {
            UIDeviceOrientation.UIDeviceOrientationLandscapeLeft -> AVCaptureVideoOrientationLandscapeRight
            UIDeviceOrientation.UIDeviceOrientationLandscapeRight -> AVCaptureVideoOrientationLandscapeLeft
            UIDeviceOrientation.UIDeviceOrientationPortraitUpsideDown -> AVCaptureVideoOrientationPortraitUpsideDown
            else -> AVCaptureVideoOrientationPortrait
        }
        val connections = listOf(photos, movies, video).map { it.connectionWithMediaType(AVMediaTypeVideo) }
        (connections + preview?.connection).filterNotNull().forEach {
            if (it.isVideoOrientationSupported()) it.videoOrientation = direction
        }
    }
    override suspend fun start() {
        val selected = camera(config.lens) ?: throw DuskCameraException(DuskCameraError.UNAVAILABLE)
        try {
            configure {
                val preset = if (config.width <= 640) AVCaptureSessionPreset640x480 else AVCaptureSessionPreset1280x720
                if (session.canSetSessionPreset(preset)) session.sessionPreset = preset
                check(session.canAddInput(selected))
                session.addInput(selected)
                input = selected
                video.videoSettings = mapOf<Any?, Any>("PixelFormatType" to
                    NSNumber.numberWithUnsignedInt(kCVPixelFormatType_32BGRA))
                video.alwaysDiscardsLateVideoFrames = true
                video.setSampleBufferDelegate(receiver, queue)
                for (output in listOf(photos, movies, video)) {
                    check(session.canAddOutput(output))
                    session.addOutput(output)
                }
            }
            UIDevice.currentDevice.beginGeneratingDeviceOrientationNotifications()
            orient()
            withContext(Dispatchers.Default) { session.startRunning() }
            if (!session.isRunning()) throw DuskCameraException(DuskCameraError.BUSY)
        } catch (failure: Exception) { stop(); throw failure }
    }
    override suspend fun lens(value: DuskLens): Outcome<Unit> {
        val next = camera(value) ?: return unavailable("lens")
        val old = checkNotNull(input)
        configure {
            session.removeInput(old)
            input = if (session.canAddInput(next)) next else old
            session.addInput(checkNotNull(input))
        }
        if (input !== next) return unavailable("lens")
        mode = AVCaptureFlashModeOff
        orient()
        return Outcome.Value(Unit)
    }
    override suspend fun flash(value: DuskFlashMode): Outcome<Unit> {
        val requested = when (value) {
            DuskFlashMode.OFF -> AVCaptureFlashModeOff
            DuskFlashMode.ON -> AVCaptureFlashModeOn
            DuskFlashMode.AUTO -> AVCaptureFlashModeAuto
        }
        if (photos.supportedFlashModes.none { (it as? NSNumber)?.longLongValue == requested }) return unavailable("flash")
        mode = requested
        return Outcome.Value(Unit)
    }
    private inline fun control(action: (AVCaptureDevice) -> Outcome<Unit>): Outcome<Unit> {
        val device = checkNotNull(input).device
        if (!device.lockForConfiguration(null)) throw DuskCameraException(DuskCameraError.BUSY)
        try { return action(device) } finally { device.unlockForConfiguration() }
    }
    override suspend fun zoom(value: Float): Outcome<Unit> = control { device ->
        if (value.toDouble() !in device.minAvailableVideoZoomFactor..device.maxAvailableVideoZoomFactor) return@control unavailable("zoom")
        device.setVideoZoomFactor(value.toDouble())
        Outcome.Value(Unit)
    }
    override suspend fun focus(x: Float, y: Float): Outcome<Unit> = control { device ->
        val layer = preview ?: return@control unavailable("focus")
        if (!device.focusPointOfInterestSupported || !device.isFocusModeSupported(AVCaptureFocusModeAutoFocus)) return@control unavailable("focus")
        val point = layer.bounds.useContents { CGPointMake(size.width * x, size.height * y) }
        device.setFocusPointOfInterest(layer.captureDevicePointOfInterestForPoint(point))
        device.setFocusMode(AVCaptureFocusModeAutoFocus)
        Outcome.Value(Unit)
    }
    override suspend fun photo(): DuskCaptureResult.Photo {
        orient()
        val options = AVCapturePhotoSettings.photoSettingsWithFormat(mapOf<Any?, Any?>(AVVideoCodecKey to AVVideoCodecTypeJPEG))
        options.flashMode = mode
        val callback = PhotoReceiver()
        pending = callback
        try {
            photos.capturePhotoWithSettings(options, callback)
            val data = callback.result.await()
            val image = checkNotNull(UIImage.imageWithData(data))
            val direction = when (image.imageOrientation.value.toInt()) {
                1, 5 -> DuskExifOrientation.DOWN
                2, 6 -> DuskExifOrientation.LEFT
                3, 7 -> DuskExifOrientation.RIGHT
                else -> DuskExifOrientation.UP
            }
            val url = destination(".jpg")
            check(data.writeToURL(url, atomically = true))
            return DuskCaptureResult.Photo(files.selected(url), orientation = direction)
        } finally { pending = null }
    }
    override suspend fun record(audio: Boolean): Outcome<Unit> {
        if (audio) {
            val device = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeAudio) ?: return unavailable("audio")
            val mic = AVCaptureDeviceInput.deviceInputWithDevice(device, null) ?: return unavailable("audio")
            if (!session.canAddInput(mic)) return unavailable("audio")
            configure { session.addInput(mic); microphone = mic }
        }
        orient()
        val movie = MovieReceiver()
        recording = movie
        movies.startRecordingToOutputFileURL(movie.url, movie)
        return Outcome.Value(Unit)
    }
    private fun detachAudio() {
        microphone?.let { mic -> configure { session.removeInput(mic) } }
        microphone = null
    }
    override suspend fun finish(): DuskCaptureResult.Video {
        val movie = checkNotNull(recording)
        movies.stopRecording()
        try {
            val duration = movie.duration.await()
            return DuskCaptureResult.Video(files.selected(movie.url), duration, "video/quicktime")
        } catch (error: Exception) { movie.url.discard(); throw error }
        finally { recording = null; detachAudio() }
    }
    override fun cancel() {
        recording?.let { movie ->
            movie.duration.cancel()
            movies.stopRecording()
            movie.url.discard()
        }
        recording = null
        detachAudio()
    }
    override fun stop() {
        pending?.result?.cancel()
        cancel()
        if (session.isRunning()) session.stopRunning()
        video.setSampleBufferDelegate(null, null)
        configure {
            session.outputs.filterIsInstance<AVCaptureOutput>().forEach { session.removeOutput(it) }
            input?.let { session.removeInput(it) }
            input = null
        }
        UIDevice.currentDevice.endGeneratingDeviceOrientationNotifications()
    }
}
