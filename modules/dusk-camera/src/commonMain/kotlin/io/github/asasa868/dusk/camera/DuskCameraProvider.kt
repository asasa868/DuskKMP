/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 创建与宿主绑定的独立采集实例。
 */
package io.github.asasa868.dusk.camera

import io.github.asasa868.dusk.camera.config.DuskCameraConfig
import io.github.asasa868.dusk.camera.capture.createEngine

public object DuskCameraProvider {
    public fun create(config: DuskCameraConfig = DuskCameraConfig()): DuskCamera = DuskCamera(config, createEngine(config))
}
