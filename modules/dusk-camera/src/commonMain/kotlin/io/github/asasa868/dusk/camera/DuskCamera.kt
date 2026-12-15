/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 串行化相机操作并在关闭或取消后阻止异步回调恢复旧状态。
 */
package io.github.asasa868.dusk.camera

import io.github.asasa868.dusk.camera.config.*
import io.github.asasa868.dusk.camera.capture.*
import io.github.asasa868.dusk.camera.analyzer.*
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.system.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlin.time.TimeSource

public class DuskCamera internal constructor(private val config: DuskCameraConfig, internal val backend: DuskCameraEngine) {
    private val status = MutableStateFlow(DuskCameraState.IDLE)
    private val elapsed = MutableStateFlow(0L)
    private val lock = Mutex()
    private var timer: Job? = null
    private var requester: PermissionRequester? = null
    private var generation = 0
    internal val cleanup = mutableSetOf<() -> Unit>()
    public val state: StateFlow<DuskCameraState> = status.asStateFlow()
    public val durationMs: StateFlow<Long> = elapsed.asStateFlow()
    init { backend.failed = { if (state.value != DuskCameraState.CLOSED) fail(it) } }
    private fun fail(code: DuskCameraError): Outcome.Failure {
        if (status.value != DuskCameraState.CLOSED) status.value = when (code) {
            DuskCameraError.BUSY -> DuskCameraState.BUSY
            DuskCameraError.DENIED -> DuskCameraState.DENIED
            DuskCameraError.UNAVAILABLE -> DuskCameraState.UNAVAILABLE
            else -> status.value
        }
        return Outcome.Failure(DuskFailure("采集失败", code.name.lowercase()))
    }
    private suspend fun <T> runAction(required: DuskCameraState, block: suspend () -> Outcome<T>): Outcome<T> {
        if (status.value == DuskCameraState.CLOSED) return fail(DuskCameraError.CLOSED)
        if (status.value != required || !lock.tryLock()) return Outcome.Failure(DuskFailure("状态不允许", "busy"))
        val ticket = generation
        return try {
            val result = block()
            if (ticket != generation) throw CancellationException("采集已停止")
            result
        } catch (e: Exception) {
            if (e is CancellationException || ticket != generation) {
                if (ticket == generation) stop() else backend.stop()
                throw CancellationException("采集取消", e)
            }
            fail((e as? DuskCameraException)?.error ?: if (required == DuskCameraState.IDLE) DuskCameraError.UNAVAILABLE else DuskCameraError.CAPTURE)
        } finally { lock.unlock() }
    }
    private suspend fun allowed(owner: PermissionRequester, key: Permission): Boolean {
        val permission = DuskCameraPermissionChecker.check(owner, key)
        return permission == PermissionStatus.GRANTED || (backend.directPermission && permission == PermissionStatus.UNSUPPORTED)
    }
    public suspend fun startWithPermission(requester: PermissionRequester): Outcome<Unit> = runAction(DuskCameraState.IDLE) {
        status.value = DuskCameraState.STARTING
        if (!allowed(requester, Permission.CAMERA)) return@runAction fail(DuskCameraError.DENIED)
        if (status.value != DuskCameraState.STARTING) throw CancellationException("采集状态已变更")
        backend.start()
        if (status.value != DuskCameraState.STARTING) throw CancellationException("采集状态已变更")
        this.requester = requester
        status.value = DuskCameraState.READY
        Outcome.Value(Unit)
    }
    public suspend fun setLens(lens: DuskLens): Outcome<Unit> = runAction(DuskCameraState.READY) { backend.lens(lens) }
    public suspend fun setFlash(mode: DuskFlashMode): Outcome<Unit> = runAction(DuskCameraState.READY) { backend.flash(mode) }
    public suspend fun setZoom(ratio: Float): Outcome<Unit> = runAction(DuskCameraState.READY) {
        if (ratio.isFinite() && ratio > 0) backend.zoom(ratio) else unavailable("zoom")
    }
    /** 坐标以预览左上角为原点，归一化到零至一。 */
    public suspend fun focus(x: Float, y: Float): Outcome<Unit> = runAction(DuskCameraState.READY) {
        if (x in 0f..1f && y in 0f..1f) backend.focus(x,y) else unavailable("focus")
    }
    public suspend fun takePhoto(): Outcome<DuskCaptureResult.Photo> = runAction(DuskCameraState.READY) { Outcome.Value(backend.photo()) }
    public suspend fun startRecording(): Outcome<Unit> = runAction(DuskCameraState.READY) {
        if (config.audio && !allowed(checkNotNull(requester), Permission.MICROPHONE)) {
            return@runAction Outcome.Failure(DuskFailure("录音授权被拒绝", "microphone_denied"))
        }
        if (state.value != DuskCameraState.READY) throw CancellationException("采集状态已变更")
        val result = backend.record(config.audio)
        if (result is Outcome.Value && state.value == DuskCameraState.READY) {
            status.value = DuskCameraState.RECORDING
            elapsed.value = 0
            val start = TimeSource.Monotonic.markNow()
            timer = CoroutineScope(Dispatchers.Default).launch {
                while (isActive) { elapsed.value = start.elapsedNow().inWholeMilliseconds; delay(100) }
            }
        }
        result
    }
    public suspend fun stopRecording(): Outcome<DuskCaptureResult.Video> = runAction(DuskCameraState.RECORDING) {
        try { Outcome.Value(backend.finish()) } finally {
            timer?.cancel()
            status.compareAndSet(DuskCameraState.RECORDING, DuskCameraState.READY)
        }
    }
    public fun setFrameAnalyzer(analyzer: DuskFrameAnalyzer?) {
        check(status.value != DuskCameraState.CLOSED)
        backend.frames.analyzer = analyzer
    }
    public suspend fun stop() { if (state.value != DuskCameraState.CLOSED) end(false) }
    public fun release() { if (state.value != DuskCameraState.CLOSED) end(true) }
    private fun end(close: Boolean) {
        generation++
        timer?.cancel()
        requester = null
        status.value = if (close) DuskCameraState.CLOSED else DuskCameraState.IDLE
        if (close) {
            backend.release()
            cleanup.toList().forEach { it() }
            cleanup.clear()
        } else backend.stop()
    }
}
