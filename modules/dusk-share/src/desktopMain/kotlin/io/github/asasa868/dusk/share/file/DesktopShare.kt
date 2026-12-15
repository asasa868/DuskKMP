/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 导出到用户选定目录，禁止覆盖已有文件。
 */
package io.github.asasa868.dusk.share.file

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*
import java.io.File
import java.nio.file.Files
import javax.swing.*

internal actual suspend fun sendFiles(host: Any?, files: List<FileRef>, mime: String, title: String?): Outcome<ShareGrant> {
    var directory = host as? File
    if (directory == null) {
        val choose = Runnable {
            val picker = JFileChooser().apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY; dialogTitle = title }
            if (picker.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) directory = picker.selectedFile
        }
        if (SwingUtilities.isEventDispatchThread()) choose.run() else SwingUtilities.invokeAndWait(choose)
    }
    val dest = checkNotNull(directory).canonicalFile
    return withContext(Dispatchers.IO) {
        val sources = files.map { it.requireHandle() as File }
        require(dest.isDirectory && sources.all { it.isFile && !dest.resolve(it.name).exists() })
        require(sources.distinctBy { it.name }.size == sources.size)
        sources.forEach { Files.copy(it.toPath(), dest.resolve(it.name).toPath()) }
        Outcome.Value(ShareGrant())
    }
}
