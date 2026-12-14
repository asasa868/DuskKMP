/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 预览借用已创建的相机资源。
 */
package io.github.asasa868.dusk.camera.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.asasa868.dusk.camera.DuskCamera

@Composable public expect fun DuskCameraPreview(camera: DuskCamera, modifier: Modifier = Modifier)
