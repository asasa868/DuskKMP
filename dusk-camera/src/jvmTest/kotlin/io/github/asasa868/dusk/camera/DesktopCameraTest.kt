/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 未打开摄像头时拒绝设备控制。
 */
package io.github.asasa868.dusk.camera

import io.github.asasa868.dusk.camera.capture.*
import io.github.asasa868.dusk.camera.config.*
import io.github.asasa868.dusk.core.Outcome
import kotlinx.coroutines.test.runTest
import kotlin.test.*
class DesktopCameraTest {
    @Test fun absentDevice() = runTest {
        val camera = DesktopCamera(DuskCameraConfig())
        assertIs<Outcome.Unsupported>(camera.flash(DuskFlashMode.ON))
        assertIs<Outcome.Unsupported>(camera.focus(0.5f,0.5f))
        camera.release()
    }
}
