/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:15"
 * @version 0.1.0-alpha01
 * @description 为每个组合创建独立文件输入，处理取消并支持重复选择相同文件。
 */
package io.github.asasa868.dusk.compose.media

import androidx.compose.runtime.*
import io.github.asasa868.dusk.core.file.*
import kotlinx.browser.document
import org.w3c.dom.HTMLInputElement

@Composable internal actual fun platformPicker(max: Int, type: MediaType, result: (List<FileRef>) -> Unit): PickerLauncher {
    val access = remember { BrowserFileAccess("picker") }
    val current by rememberUpdatedState(result)
    val input = remember { (document.createElement("input") as HTMLInputElement).apply {
        this.type = "file"
        accept = type.accept
        multiple = max > 1
        hidden = true
    } }
    DisposableEffect(input) {
        document.body?.appendChild(input)
        input.addEventListener("cancel", { current(emptyList()) })
        input.addEventListener("change", {
            val files = input.files
            val selected = if (files == null) emptyList() else List(files.length) { files.item(it)!! }
            current(if (validSelection(selected.map { it.type }, max, type)) selected.map { access.selected(it) } else emptyList())
        })
        onDispose { input.parentNode?.removeChild(input) }
    }
    return remember { PickerLauncher { input.value = ""; input.click() } }
}
