/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 分析器独占当前帧，积压时仅保留最新一帧。
 */
package io.github.asasa868.dusk.camera.analyzer

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow

public enum class FrameFormat { I420, BGR, RGBA }
public class DuskFrame internal constructor(
    public val bytes: ByteArray, public val width: Int, public val height: Int,
    public val format: FrameFormat, public val rotation: Int, private val recycle: () -> Unit = {},
) {
    private val released = MutableStateFlow(false)
    public fun close() { if (released.compareAndSet(false,true)) recycle() }
}
public fun interface DuskFrameAnalyzer { public fun analyze(frame: DuskFrame) }
internal class LatestFrame(dispatcher: CoroutineDispatcher = Dispatchers.Default) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val queue = Channel<DuskFrame>(Channel.CONFLATED, onUndeliveredElement = { it.close() })
    private val target = MutableStateFlow<DuskFrameAnalyzer?>(null)
    var analyzer: DuskFrameAnalyzer?
        get() = target.value
        set(value) { target.value = value }
    init {
        scope.launch {
            for (frame in queue) try { analyzer?.analyze(frame) }
            catch (_: Exception) { /* 单次分析异常不终止后续帧。 */ }
            finally { frame.close() }
        }
    }
    fun offer(frame: DuskFrame) { if (analyzer == null || queue.trySend(frame).isFailure) frame.close() }
    fun close() { analyzer = null; queue.cancel(); scope.cancel() }
}
