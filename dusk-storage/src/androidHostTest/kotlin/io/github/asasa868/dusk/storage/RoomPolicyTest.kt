/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:57"
 * @version 0.1.0-alpha01
 * @description 检查发布默认值与不完整迁移链。
 */
package io.github.asasa868.dusk.storage

import io.github.asasa868.dusk.storage.room.RoomOptions
import kotlin.test.*

class RoomPolicyTest {
    @Test fun rejectUnsafeOptions() {
        assertFails { RoomOptions(1, mainThread = true) }
        assertFails { RoomOptions(1, destructive = true) }
        assertFails { RoomOptions(2) }
        assertEquals(1, RoomOptions(1).version)
    }
}
