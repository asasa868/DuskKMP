/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 核对低版本及新版可使用的方向角。
 */
package io.github.asasa868.dusk.camera

import io.github.asasa868.dusk.camera.capture.*
import kotlin.test.*
class AndroidCameraTest {
    @Test fun rotations() { assertEquals(listOf(0,90,180,270),DuskExifOrientation.entries.map { it.degrees }) }
}
