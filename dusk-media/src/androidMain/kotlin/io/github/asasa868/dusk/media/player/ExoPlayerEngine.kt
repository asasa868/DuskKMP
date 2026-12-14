/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 按目录共享缓存并按请求头隔离分段，借用网络客户端不接管其生命周期。
 */
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package io.github.asasa868.dusk.media.player

import androidx.media3.common.*
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.*
import androidx.media3.datasource.cache.*
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import io.github.asasa868.dusk.media.config.*
import okhttp3.OkHttpClient
import java.io.File
import java.security.MessageDigest

internal actual fun engine(config: DuskMediaConfig): DuskPlayerEngine = ExoDuskPlayerEngine(config)
private val defaultClient by lazy { OkHttpClient() }
private class SharedCache(val limit: Long, val value: SimpleCache, var users: Int = 0)
private val caches = mutableMapOf<File, SharedCache>()
internal fun mediaError(code: Int): DuskMediaError = when (code) {
    in 2000..2999 -> DuskMediaError.NETWORK
    in 3000..3999, 4004, 4005 -> DuskMediaError.FORMAT
    else -> DuskMediaError.DECODE
}

internal class ExoDuskPlayerEngine(private val config: DuskMediaConfig) : DuskPlayerEngine {
    private val client = when (val transport = config.transport) {
        null -> defaultClient
        is BorrowedOkHttp -> transport.client
        else -> throw DuskMediaException(DuskMediaError.UNAVAILABLE)
    }
    private val dir = File(config.cacheDir?.requireHandle() as File? ?: app.cacheDir, "dusk-media").canonicalFile
    private val cache = if (config.cacheBytes == 0L) null else caches.getOrPut(dir) {
        SharedCache(config.cacheBytes, SimpleCache(dir, LeastRecentlyUsedCacheEvictor(config.cacheBytes), StandaloneDatabaseProvider(app)))
    }.also { require(it.limit == config.cacheBytes); it.users++ }
    val native = ExoPlayer.Builder(app).build().apply {
        setAudioAttributes(AudioAttributes.DEFAULT, config.audio.focus)
        setHandleAudioBecomingNoisy(config.audio.pauseOnUnplug)
    }
    override fun prepare(item: DuskMediaItem) {
        if (item.headers.isNotEmpty() && !item.url.startsWith("http://") && !item.url.startsWith("https://")) {
            throw DuskMediaException(DuskMediaError.HEADERS)
        }
        val upstream = DefaultDataSource.Factory(app, OkHttpDataSource.Factory(client).setDefaultRequestProperties(item.headers))
        val partition = item.headers.toSortedMap().entries.joinToString("\n") { it.key + ":" + it.value }
        val source = cache?.let { shared ->
            CacheDataSource.Factory().setCache(shared.value).setUpstreamDataSourceFactory(upstream)
                .setCacheKeyFactory { spec ->
                    val identity = partition + "\n" + (spec.key ?: spec.uri.toString())
                    MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString("") { "%02x".format(it) }
                }
        } ?: upstream
        native.setMediaSource(DefaultMediaSourceFactory(source).createMediaSource(MediaItem.fromUri(item.url)))
        native.prepare()
    }
    override fun play() = native.play()
    override fun pause() = native.pause()
    override fun stop() { native.pause(); native.stop(); native.clearMediaItems() }
    override fun seekTo(ms: Long) = native.seekTo(ms)
    override fun setSpeed(rate: Float) = native.setPlaybackSpeed(rate)
    override fun release() {
        native.release()
        if (cache != null && --cache.users == 0) caches.remove(dir)?.value?.release()
    }
    override fun snapshot(): DuskPlaybackSnapshot {
        val error = native.playerError?.let { mediaError(it.errorCode) }
        val state = if (error != null) DuskPlaybackState.ERROR else when (native.playbackState) {
            Player.STATE_READY -> DuskPlaybackState.READY
            Player.STATE_BUFFERING -> DuskPlaybackState.BUFFERING
            Player.STATE_ENDED -> DuskPlaybackState.ENDED
            else -> DuskPlaybackState.IDLE
        }
        return DuskPlaybackSnapshot(state, native.currentPosition, native.duration.takeIf { it >= 0 },
            native.playbackParameters.speed, native.isPlaying, error)
    }
}
