/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:06"
 * @version 0.1.0-alpha01
 * @description 预览随布局更新方向和对焦坐标，离开组合时解除图层绑定。
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.camera.preview

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import io.github.asasa868.dusk.camera.DuskCamera
import io.github.asasa868.dusk.camera.capture.IosCamera
import platform.AVFoundation.*
import platform.UIKit.UIView

private class PreviewView(val engine: IosCamera) : UIView() {
    val video = AVCaptureVideoPreviewLayer.layerWithSession(engine.session)
    init {
        video.videoGravity = AVLayerVideoGravityResizeAspectFill
        layer.addSublayer(video)
        engine.preview = video
    }
    override fun layoutSubviews() {
        super.layoutSubviews()
        video.frame = bounds
        engine.orient()
    }
    fun detach() {
        if (engine.preview === video) engine.preview = null
        video.session = null
        video.removeFromSuperlayer()
    }
}

@Composable public actual fun DuskCameraPreview(camera: DuskCamera, modifier: Modifier) {
    key(camera) {
        UIKitView(factory = { PreviewView(camera.backend as IosCamera) }, modifier = modifier,
            onRelease = { it.detach() })
    }
}
