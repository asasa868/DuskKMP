/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 定义采集引擎及文件结果，授权拒绝和设备缺失分别上报。
 */
package io.github.asasa868.dusk.camera.capture

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.FileRef
import io.github.asasa868.dusk.core.system.*
import io.github.asasa868.dusk.camera.config.*
import io.github.asasa868.dusk.camera.analyzer.*

public enum class DuskCameraState { IDLE, STARTING, READY, BUSY, DENIED, UNAVAILABLE, RECORDING, CLOSED }
public enum class DuskCameraError { BUSY, DENIED, UNAVAILABLE, CLOSED, CAPTURE, RECORDING }
public class DuskCameraException(public val error: DuskCameraError) : IllegalStateException(error.name)
public enum class DuskExifOrientation(public val degrees: Int) { UP(0), RIGHT(90), DOWN(180), LEFT(270) }
public sealed interface DuskCaptureResult {
    public val file: FileRef
    public val mediaType: String
    public data class Photo(override val file: FileRef, override val mediaType: String = "image/jpeg",
        val orientation: DuskExifOrientation = DuskExifOrientation.UP) : DuskCaptureResult
    public data class Video(override val file: FileRef, val durationMs: Long, override val mediaType: String = "video/mp4") : DuskCaptureResult
}
public object DuskCameraPermissionChecker {
    public suspend fun check(requester: PermissionRequester, permission: Permission): PermissionStatus =
        requester.requestAwait(listOf(permission)).getValue(permission)
}
internal fun unavailable(feature: String): Outcome.Unsupported = Outcome.Unsupported("camera.$feature", "设备未提供此能力")
internal expect fun createEngine(config: DuskCameraConfig): DuskCameraEngine
internal abstract class DuskCameraEngine {
    val frames = LatestFrame()
    open val directPermission: Boolean = false
    var failed: (DuskCameraError) -> Unit = {}
    abstract suspend fun start()
    abstract fun stop()
    open fun release() { stop(); frames.close() }
    open suspend fun lens(value: DuskLens): Outcome<Unit> = unavailable("lens")
    open suspend fun flash(value: DuskFlashMode): Outcome<Unit> = unavailable("flash")
    open suspend fun zoom(value: Float): Outcome<Unit> = unavailable("zoom")
    open suspend fun focus(x: Float, y: Float): Outcome<Unit> = unavailable("focus")
    abstract suspend fun photo(): DuskCaptureResult.Photo
    abstract suspend fun record(audio: Boolean): Outcome<Unit>
    abstract suspend fun finish(): DuskCaptureResult.Video
    abstract fun cancel()
}
