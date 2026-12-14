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

class ShareDesktopTest {
    @Test fun exportCopy() = runTest {
        val root = java.nio.file.Files.createTempDirectory("export").toFile()
        val source = root.resolve("a").apply { writeText("内容") }
        val dir = root.resolve("dest").apply { mkdir() }
        try {
            val share = DuskShare(dir)
            val files = listOf(DesktopFileAccess("test").selected(source))
            assertIs<Outcome.Value<*>>(share.send(files, "text/plain"))
            assertEquals("内容", dir.resolve("a").readText())
            assertIs<Outcome.Failure>(share.send(files, "text/plain"))
        } finally { dir.resolve("a").delete(); dir.delete(); source.delete(); root.delete() }
    }
}
