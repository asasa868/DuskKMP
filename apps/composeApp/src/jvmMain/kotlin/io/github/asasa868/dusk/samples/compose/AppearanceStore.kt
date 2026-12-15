/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:31"
 * @version 0.1.0-alpha01
 * @description 独立示例偏好仓按平台选择持久化后端。
 */
package io.github.asasa868.dusk.samples.compose

import androidx.compose.runtime.Composable
import io.github.asasa868.dusk.storage.plugin.*

@Composable internal actual fun appearanceStore(): StorageLocation = desktopStorage(java.io.File(System.getProperty("user.home"), ".duskkmp/sample"))
