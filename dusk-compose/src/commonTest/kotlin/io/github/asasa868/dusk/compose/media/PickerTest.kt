/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:26"
 * @version 0.1.0-alpha01
 * @description 覆盖单选、多选、越界、取消和混入非媒体。
 */
package io.github.asasa868.dusk.compose.media

import kotlin.test.*

class PickerTest {
    @Test fun selectionLimits() {
        val files = listOf("image/png", "video/mp4")
        assertTrue(validSelection(files.take(1), 1, MediaType.IMAGE))
        assertTrue(validSelection(files, 2, MediaType.BOTH))
        assertFalse(validSelection(files, 1, MediaType.BOTH))
        assertFalse(validSelection(files, 2, MediaType.IMAGE))
        assertFalse(validSelection(listOf(null), 1, MediaType.BOTH))
        assertFalse(validSelection(listOf("text/plain"), 1, MediaType.BOTH))
        assertFalse(validSelection(emptyList(), 1, MediaType.VIDEO))
    }
}
