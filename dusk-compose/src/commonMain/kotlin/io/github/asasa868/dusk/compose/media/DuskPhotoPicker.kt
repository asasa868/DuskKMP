/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:15"
 * @version 0.1.0-alpha01
 * @description 仅交付类型和数量均有效的授权，取消或越界统一返回空列表。
 */
package io.github.asasa868.dusk.compose.media

import androidx.compose.runtime.*
import io.github.asasa868.dusk.core.file.FileRef

public enum class MediaType(public val accept: String) { IMAGE("image/*"), VIDEO("video/*"), BOTH("image/*,video/*") }
public fun interface PickerLauncher { public fun launch() }

internal fun validSelection(types: List<String?>, max: Int, type: MediaType): Boolean =
    types.size in 1..max && types.all { mime ->
        mime != null && mime.substringAfter('/', "").isNotBlank() &&
            (type != MediaType.VIDEO && mime.startsWith("image/") || type != MediaType.IMAGE && mime.startsWith("video/"))
    }

public object DuskPhotoPicker {
    @Composable public fun rememberLauncher(maxItems: Int, mediaType: MediaType, result: (List<FileRef>) -> Unit): PickerLauncher {
        require(maxItems > 0)
        val current by rememberUpdatedState(result)
        return key(maxItems, mediaType) {
            var pending by remember { mutableStateOf(false) }
            val launcher = platformPicker(maxItems, mediaType) { files ->
                if (pending) { pending = false; current(files) }
            }
            remember(launcher) { PickerLauncher {
                if (!pending) {
                    pending = true
                    try { launcher.launch() } catch (error: Exception) {
                        if (!pending) throw error
                        pending = false
                        current(emptyList())
                    }
                }
            } }
        }
    }
}

@Composable internal expect fun platformPicker(max: Int, type: MediaType, result: (List<FileRef>) -> Unit): PickerLauncher
