/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:50"
 * @version 0.1.0-alpha01
 * @description 只通过系统内容解析器打开授权地址。
 */
package io.github.asasa868.dusk.network.transfer

import android.content.ContentResolver
import android.net.Uri
import io.github.asasa868.dusk.core.file.FileRef
import java.io.*

public class AndroidFiles(private val resolver: ContentResolver) : StreamFiles() {
    override fun input(file: FileRef): InputStream = checkNotNull(resolver.openInputStream(file.requireHandle() as Uri))
    override fun output(file: FileRef): OutputStream = checkNotNull(resolver.openOutputStream(file.requireHandle() as Uri, "wt"))
}
