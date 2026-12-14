/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:15"
 * @version 0.1.0-alpha01
 * @description 绑定当前桌面窗口，关闭对话框后再次校验媒体类型与数量。
 */
package io.github.asasa868.dusk.compose.media

import androidx.compose.runtime.*
import io.github.asasa868.dusk.core.file.*
import java.awt.*
import java.nio.file.Files

@Composable internal actual fun platformPicker(max: Int, type: MediaType, result: (List<FileRef>) -> Unit): PickerLauncher {
    val access = remember { DesktopFileAccess("picker") }
    val current by rememberUpdatedState(result)
    return remember { PickerLauncher {
        val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow as? Frame
        val dialog = FileDialog(owner, "选择媒体", FileDialog.LOAD)
        val files = try {
            dialog.isMultipleMode = max > 1
            dialog.setFilenameFilter { dir, name -> validSelection(listOf(Files.probeContentType(dir.resolve(name).toPath())), 1, type) }
            dialog.isVisible = true
            dialog.files.toList()
        } finally { dialog.dispose() }
        current(if (validSelection(files.map { Files.probeContentType(it.toPath()) }, max, type))
            files.map { access.selected(it) } else emptyList())
    } }
}
