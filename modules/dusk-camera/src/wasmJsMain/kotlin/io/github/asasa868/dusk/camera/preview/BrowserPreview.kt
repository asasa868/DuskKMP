/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 将原生视频对齐组合区域，退出后移除元素。
 */
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)
package io.github.asasa868.dusk.camera.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.*
import io.github.asasa868.dusk.camera.DuskCamera
import io.github.asasa868.dusk.camera.capture.BrowserCamera

private fun place(v: JsAny, x: Float, y: Float, w: Float, h: Float): Unit = js("""
(() => {
    const px = n => n / devicePixelRatio + 'px';
    Object.assign(v.style,{position:'fixed',left:px(x),top:px(y),width:px(w),height:px(h),objectFit:'contain',pointerEvents:'none'});
    if (!v.isConnected) document.body.appendChild(v);
})()
""")
private fun remove(v: JsAny): Unit = js("v.remove()")
@Composable public actual fun DuskCameraPreview(camera: DuskCamera, modifier: Modifier) {
    val video = (camera.backend as BrowserCamera).video
    Box(modifier.onGloballyPositioned {
        val bounds = it.boundsInWindow()
        place(video, bounds.left, bounds.top, bounds.width, bounds.height)
    })
    DisposableEffect(video) { onDispose { remove(video) } }
}
