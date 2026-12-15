/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 在显式验收入口执行录制、图片副本与回放，离开页面释放资源。
 */
package io.github.asasa868.dusk.samples.compose

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import io.github.asasa868.dusk.camera.*
import io.github.asasa868.dusk.camera.config.*
import io.github.asasa868.dusk.camera.preview.*
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.FileRef
import io.github.asasa868.dusk.core.system.PermissionRequester
import io.github.asasa868.dusk.media.*
import io.github.asasa868.dusk.media.player.*
import io.github.asasa868.dusk.media.image.*
import io.github.asasa868.dusk.media.ui.*
import io.github.asasa868.dusk.media.session.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

@Composable public fun MediaJourney(
    permissions: PermissionRequester, fixture: String?, url: (FileRef) -> String, dispose: (String) -> Unit,
    complete: () -> Unit,
) {
    val camera = remember { DuskCameraProvider.create(DuskCameraConfig(width = 320,height = 240)) }
    val player = remember { DuskMedia.createPlayer() }
    val session = remember { PlaybackSession() }
    Row(Modifier.fillMaxSize()) {
        DuskCameraPreview(camera,Modifier.weight(1f).fillMaxHeight())
        DuskPlayerSurface(player,Modifier.weight(1f).fillMaxHeight())
    }
    DisposableEffect(player) { onDispose { camera.release(); player.release() } }
    LaunchedEffect(player) {
        suspend fun play(item: DuskMediaItem) {
            player.prepare(item)
            player.play()
            val result = withTimeout(18000) { player.state.first { it.state == DuskPlaybackState.ENDED || it.state == DuskPlaybackState.ERROR } }
            println("DuskM5 playback=" + result.state + " error=" + result.error + " position=" + result.positionMs)
            player.stop()
        }
        try {
            println("DuskM5 session=" + session.attach(player))
            var frames = 0
            camera.setFrameAnalyzer { if (frames++ == 0) println("DuskM5 frame=" + it.format + " bytes=" + it.bytes.size) }
            val opened = withTimeout(15000) { camera.startWithPermission(permissions) }
            println("DuskM5 camera=" + camera.state.value)
            if (opened is Outcome.Value) {
                val photo = (camera.takePhoto() as Outcome.Value).value
                val image = DuskImages.compress(photo.file)
                println("DuskM5 image=" + (image is Outcome.Value) + " type=" + photo.mediaType)
                check(camera.startRecording() is Outcome.Value)
                delay(1800)
                val movie = (camera.stopRecording() as Outcome.Value).value
                println("DuskM5 video=" + movie.mediaType + " duration=" + movie.durationMs)
                camera.stop()
                val ref = url(movie.file)
                try { play(DuskMediaItem(ref)) } finally { dispose(ref) }
            } else if (fixture == null) play(DuskMediaItem("file:///unavailable.mp4"))
            fixture?.let { base ->
                for (extension in listOf("mp4","m3u8","mpd")) repeat(2) {
                    println("DuskM5 format=$extension round=$it")
                    play(DuskMediaItem("$base/clip.$extension",mapOf("X-Dusk" to "fixture")))
                }
            }
            println("DuskM5 complete")
        } finally { camera.release(); session.close(); player.release(); complete() }
    }
}
