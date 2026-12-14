/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 按设备选择镜头与声音，默认静音拍摄。
 */
package io.github.asasa868.dusk.camera.config

public enum class DuskLens { FRONT, BACK }
public enum class DuskFlashMode { OFF, ON, AUTO }
public data class DuskCameraConfig(
    val lens: DuskLens = DuskLens.BACK, val audio: Boolean = false,
    val width: Int = 1280, val height: Int = 720,
) {
    init { require(width > 0 && height > 0) }
}
