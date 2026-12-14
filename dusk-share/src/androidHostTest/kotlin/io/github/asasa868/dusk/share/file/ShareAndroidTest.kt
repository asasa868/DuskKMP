/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 核对平台行为、边界和拒绝原因。
 */
package io.github.asasa868.dusk.share.file

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class ShareAndroidTest {
    @Test fun rejectOutside() {
        val root = java.nio.file.Files.createTempDirectory("share").toFile().canonicalFile
        val inside = root.resolve("a").apply { writeText("a") }
        val outside = java.io.File.createTempFile("outside", null)
        try {
            assertEquals(inside.canonicalFile, checked(inside, listOf(root)))
            for (item in listOf(root, outside, root.resolve("missing"))) assertFails { checked(item, listOf(root)) }
        } finally { inside.delete(); root.delete(); outside.delete() }
    }
}
