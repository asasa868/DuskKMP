/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:15"
 * @version 0.1.0-alpha01
 * @description 使用系统文档选择器返回带安全作用域的媒体句柄。
 */
package io.github.asasa868.dusk.compose.media

import androidx.compose.runtime.*
import io.github.asasa868.dusk.core.file.*
import platform.Foundation.NSURL
import platform.UIKit.*
import platform.UniformTypeIdentifiers.*
import platform.darwin.NSObject

@Composable internal actual fun platformPicker(max: Int, type: MediaType, result: (List<FileRef>) -> Unit): PickerLauncher {
    val access = remember { IosFileAccess("picker") }
    val current by rememberUpdatedState(result)
    val delegate = remember { object : NSObject(), UIDocumentPickerDelegateProtocol {
        override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) = current(emptyList())
        override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
            val urls = didPickDocumentsAtURLs.filterIsInstance<NSURL>()
            val types = urls.map { it.pathExtension?.let { ext -> UTType.typeWithFilenameExtension(ext)?.preferredMIMEType } }
            current(if (validSelection(types, max, type)) urls.map { access.selected(it) } else emptyList())
        }
    } }
    val picker = remember {
        val types = listOfNotNull(UTTypeImage.takeIf { type != MediaType.VIDEO }, UTTypeMovie.takeIf { type != MediaType.IMAGE })
        UIDocumentPickerViewController(forOpeningContentTypes = types).apply { allowsMultipleSelection = max > 1 }
    }
    DisposableEffect(picker) {
        picker.delegate = delegate
        onDispose { picker.delegate = null; picker.dismissViewControllerAnimated(false, null) }
    }
    return remember { PickerLauncher {
        checkNotNull(UIApplication.sharedApplication.keyWindow?.rootViewController).presentViewController(picker, true, null)
    } }
}
