/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 以图像画布显示最新采集帧。
 */
package io.github.asasa868.dusk.camera.preview

import io.github.asasa868.dusk.camera.DuskCamera
import io.github.asasa868.dusk.camera.capture.DesktopCamera
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier

@Composable public actual fun DuskCameraPreview(camera: DuskCamera, modifier: Modifier) {
    (camera.backend as DesktopCamera).preview.collectAsState().value?.let { Image(it,null,modifier) }
}
