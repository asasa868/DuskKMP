/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 检查未启动和重复关闭时没有残留轨道。
 */
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package io.github.asasa868.dusk.camera

import io.github.asasa868.dusk.camera.capture.*
import io.github.asasa868.dusk.camera.config.*
import kotlin.test.*
private fun inactive(video: JsAny): Boolean = js("video instanceof HTMLVideoElement && !video.srcObject")
class BrowserCameraTest {
    @Test fun tracks() {
        val camera = BrowserCamera(DuskCameraConfig())
        camera.stop(); camera.release()
        assertTrue(inactive(camera.video))
    }
}
