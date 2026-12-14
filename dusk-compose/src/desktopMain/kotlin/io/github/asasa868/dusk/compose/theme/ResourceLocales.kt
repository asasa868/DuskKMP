/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:19"
 * @version 0.1.0-alpha01
 * @description 窗口内按语言列表提供资源，保留其他窗口的系统配置。
 */
package io.github.asasa868.dusk.compose.theme

import androidx.compose.runtime.*
import androidx.compose.ui.text.intl.Locale

@Composable internal actual fun PlatformLocales(tags: List<String>, content: @Composable () -> Unit) {
    val chain = remember(tags) { (tags + Locale.current.toLanguageTag()).distinct() }
    CompositionLocalProvider(LocalAppLocales provides chain, content = content)
}
