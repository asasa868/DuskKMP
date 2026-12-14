/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 随宿主回收仍在使用的相机。
 */
package io.github.asasa868.dusk.camera.plugin

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.camera.*
import io.github.asasa868.dusk.camera.config.DuskCameraConfig

public class DuskCameraRuntime internal constructor(private val config: DuskCameraConfig) : DuskService() {
    private val cameras = mutableSetOf<DuskCamera>()
    public fun create(): DuskCamera {
        ensureServiceActive()
        return DuskCameraProvider.create(config).also { camera ->
            cameras.add(camera)
            camera.cleanup.add { cameras.remove(camera) }
        }
    }
    override suspend fun close() { cameras.toList().forEach { it.release() } }
}
public object CameraPlugin : DuskPlugin<DuskCameraConfig, DuskCameraRuntime> {
    override val key: ServiceKey<DuskCameraRuntime> = ServiceKey("camera")
    override fun freeze(configuration: DuskCameraConfig): DuskCameraConfig = configuration.copy()
    override suspend fun create(context: DuskContext, configuration: DuskCameraConfig): ResourceBinding<DuskCameraRuntime> =
        ResourceBinding(DuskCameraRuntime(configuration))
}
