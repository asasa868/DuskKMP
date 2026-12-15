/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:50"
 * @version 0.1.0-alpha01
 * @description 校验选择后的规范路径，拒绝符号链接改向。
 */
package io.github.asasa868.dusk.network.transfer

import io.github.asasa868.dusk.core.file.FileRef
import java.io.*

public class DesktopFiles : StreamFiles() {
    private fun resolve(file: FileRef): File = (file.requireHandle() as File).also { check(it == it.canonicalFile) }
    override fun input(file: FileRef): InputStream = resolve(file).inputStream()
    override fun output(file: FileRef): OutputStream = resolve(file).outputStream()
}
