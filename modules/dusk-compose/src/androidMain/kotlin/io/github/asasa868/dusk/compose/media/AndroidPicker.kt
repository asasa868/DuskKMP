/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:15"
 * @version 0.1.0-alpha01
 * @description 使用系统媒体契约，缺少选择器时由活动库降级到打开文档。
 */
package io.github.asasa868.dusk.compose.media

import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import io.github.asasa868.dusk.core.file.*
import kotlinx.coroutines.*

@Composable internal actual fun platformPicker(max: Int, type: MediaType, result: (List<FileRef>) -> Unit): PickerLauncher {
    val resolver = LocalContext.current.contentResolver
    val access = remember(resolver) { AndroidFileAccess("picker", resolver) }
    val scope = rememberCoroutineScope()
    fun deliver(uris: List<Uri>) {
        scope.launch {
            val files = withContext(Dispatchers.IO) {
                runCatching {
                    if (uris.size <= max && validSelection(uris.map(resolver::getType), max, type))
                        uris.map { access.selected(it) } else emptyList()
                }.getOrDefault(emptyList())
            }
            result(files)
        }
    }
    val request = PickVisualMediaRequest(when (type) {
        MediaType.IMAGE -> PickVisualMedia.ImageOnly
        MediaType.VIDEO -> PickVisualMedia.VideoOnly
        MediaType.BOTH -> PickVisualMedia.ImageAndVideo
    })
    return if (max == 1) {
        val single = rememberLauncherForActivityResult(PickVisualMedia()) { deliver(listOfNotNull(it)) }
        remember(single) { PickerLauncher { single.launch(request) } }
    } else {
        val limit = if (Build.VERSION.SDK_INT >= 33) minOf(max, MediaStore.getPickImagesMaxLimit()) else max
        val multiple = rememberLauncherForActivityResult(PickMultipleVisualMedia(limit)) { deliver(it) }
        remember(multiple) { PickerLauncher { multiple.launch(request) } }
    }
}
