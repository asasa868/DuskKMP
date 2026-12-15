/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 统一播放控制和状态快照，异步事件只在当前资源有效时发布。
 */
package io.github.asasa868.dusk.media.player

import io.github.asasa868.dusk.media.audio.*
import io.github.asasa868.dusk.media.config.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

public data class DuskMediaItem(val url: String, val headers: Map<String, String> = emptyMap()) {
    init {
        require(url.isNotBlank())
        require(headers.keys.map { it.lowercase() }.distinct().size == headers.size)
        headers.forEach { (name, value) ->
            require(name.matches(Regex("[a-zA-Z0-9_-]+")) && value.none { it.code < 32 || it.code > 126 })
            require(name.lowercase() !in setOf("host", "range", "connection", "content-length", "accept-encoding"))
        }
    }
    override fun toString(): String = "DuskMediaItem(已隐藏地址和请求头)"
}

public enum class DuskPlaybackState { IDLE, BUFFERING, READY, ENDED, ERROR, RELEASED }
public enum class DuskMediaError { FORMAT, NETWORK, DECODE, RELEASED, HEADERS, UNAVAILABLE, CACHE }
public class DuskMediaException(public val error: DuskMediaError) : IllegalStateException(error.name)
public object DuskMediaErrorMapper {
    public fun map(cause: Throwable): DuskMediaError = when (cause) {
        is DuskMediaException -> cause.error
        is IllegalArgumentException -> DuskMediaError.FORMAT
        else -> DuskMediaError.DECODE
    }
}
public data class DuskPlaybackSnapshot(
    val state: DuskPlaybackState = DuskPlaybackState.IDLE,
    val positionMs: Long = 0, val durationMs: Long? = null,
    val speed: Float = 1f, val playing: Boolean = false, val error: DuskMediaError? = null,
)

public interface DuskPlayerEngine {
    public fun prepare(item: DuskMediaItem)
    public fun play()
    public fun pause()
    public fun seekTo(ms: Long)
    public fun setSpeed(rate: Float)
    public fun stop()
    public fun release()
    public fun snapshot(): DuskPlaybackSnapshot
}

internal expect fun engine(config: DuskMediaConfig): DuskPlayerEngine

/** 在平台界面线程调用。视图只借用引擎，创建者负责最终释放。 */
public class DuskPlayer internal constructor(
    internal val backend: DuskPlayerEngine,
    internal val policy: AudioPolicy,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    private val mutable = MutableStateFlow(DuskPlaybackSnapshot())
    public val state: StateFlow<DuskPlaybackSnapshot> = mutable.asStateFlow()
    private var monitor: Job? = null
    internal val cleanup = mutableSetOf<() -> Unit>()
    internal var released = false
        private set
    private fun command(action: () -> Unit) {
        if (released) throw DuskMediaException(DuskMediaError.RELEASED)
        try {
            action()
            mutable.value = backend.snapshot()
        } catch (cause: Exception) {
            if (cause is CancellationException) throw cause
            monitor?.cancel()
            mutable.value = DuskPlaybackSnapshot(DuskPlaybackState.ERROR, error = DuskMediaErrorMapper.map(cause))
        }
    }
    public fun prepare(item: DuskMediaItem): Unit = command {
        monitor?.cancel()
        mutable.value = DuskPlaybackSnapshot(DuskPlaybackState.BUFFERING)
        backend.prepare(item.copy(headers = item.headers.toMap()))
        monitor = CoroutineScope(dispatcher).launch {
            while (isActive) {
                delay(150)
                command {}
            }
        }
    }
    public fun play(): Unit = command { backend.play() }
    public fun pause(): Unit = command { backend.pause() }
    public fun seekTo(ms: Long): Unit = command { require(ms >= 0); backend.seekTo(ms) }
    public fun setSpeed(rate: Float): Unit = command { require(rate.isFinite() && rate > 0); backend.setSpeed(rate) }
    public fun stop(): Unit = command { monitor?.cancel(); backend.stop() }
    public fun release() {
        if (released) return
        released = true
        monitor?.cancel()
        try { cleanup.toList().forEach { it() } } finally {
            cleanup.clear()
            mutable.value = DuskPlaybackSnapshot(DuskPlaybackState.RELEASED)
            backend.release()
        }
    }
}
