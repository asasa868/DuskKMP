/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:06"
 * @version 0.1.0-alpha01
 * @description 用系统播放器跟踪进度与结束事件，无法保证自定义请求头时拒绝播放。
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.media.player

import io.github.asasa868.dusk.media.config.DuskMediaConfig
import platform.AVFoundation.*
import platform.CoreMedia.*
import platform.Foundation.*

internal actual fun engine(config: DuskMediaConfig): DuskPlayerEngine = IosPlayer(config)

internal class IosPlayer(private val config: DuskMediaConfig) : DuskPlayerEngine {
    val native = AVPlayer()
    private var speed = 1f
    private var ended = false
    private var observer: Any? = null
    private var error: DuskMediaError? = null

    override fun prepare(item: DuskMediaItem) {
        stop()
        val url = NSURL.URLWithString(item.url)
        error = when {
            item.headers.isNotEmpty() -> DuskMediaError.HEADERS
            url == null || url.scheme !in setOf("http", "https", "file") -> DuskMediaError.FORMAT
            config.cacheDir != null -> DuskMediaError.CACHE
            config.transport != null -> DuskMediaError.UNAVAILABLE
            else -> null
        }
        if (error != null) return
        val next = AVPlayerItem.playerItemWithURL(checkNotNull(url))
        observer = NSNotificationCenter.defaultCenter.addObserverForName(
            AVPlayerItemDidPlayToEndTimeNotification, next, NSOperationQueue.mainQueue,
        ) { if (native.currentItem == next) ended = true }
        native.replaceCurrentItemWithPlayerItem(next)
    }
    override fun play() {
        if (ended) seekTo(0)
        if (native.currentItem != null) native.rate = speed
    }
    override fun pause() { native.pause() }
    override fun seekTo(ms: Long) {
        ended = false
        native.seekToTime(CMTimeMake(ms, 1000))
    }
    override fun setSpeed(rate: Float) {
        speed = rate
        if (native.rate != 0f) native.rate = rate
    }
    override fun stop() {
        observer?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        observer = null
        native.pause()
        native.replaceCurrentItemWithPlayerItem(null)
        ended = false
        error = null
    }
    override fun release() = stop()
    override fun snapshot(): DuskPlaybackSnapshot {
        error?.let { return DuskPlaybackSnapshot(DuskPlaybackState.ERROR, error = it) }
        val item = native.currentItem ?: return DuskPlaybackSnapshot()
        if (item.status == AVPlayerItemStatusFailed) {
            val failure = if (item.error?.domain == NSURLErrorDomain) DuskMediaError.NETWORK else DuskMediaError.DECODE
            return DuskPlaybackSnapshot(DuskPlaybackState.ERROR, error = failure)
        }
        val state = when {
            ended -> DuskPlaybackState.ENDED
            item.status != AVPlayerItemStatusReadyToPlay || native.timeControlStatus == AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate -> DuskPlaybackState.BUFFERING
            else -> DuskPlaybackState.READY
        }
        val duration = CMTimeGetSeconds(item.duration).takeIf { it.isFinite() }?.let { (it * 1000).toLong() }
        return DuskPlaybackSnapshot(state, (CMTimeGetSeconds(native.currentTime()) * 1000).toLong(),
            duration, speed, native.timeControlStatus == AVPlayerTimeControlStatusPlaying)
    }
}
