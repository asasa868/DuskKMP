/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 绑定当前窗口与预览，退出组合释放摄像头占用。
 */
package io.github.asasa868.dusk.camera.preview

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.camera.view.PreviewView
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.asasa868.dusk.camera.DuskCamera
import io.github.asasa868.dusk.camera.capture.CameraXDuskCameraEngine

@Composable public actual fun DuskCameraPreview(camera: DuskCamera, modifier: Modifier) {
    val engine = camera.backend as CameraXDuskCameraEngine
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    AndroidView({ PreviewView(it) }, modifier, onRelease = { engine.detach(it) }) { engine.attach(it, owner) }
}
