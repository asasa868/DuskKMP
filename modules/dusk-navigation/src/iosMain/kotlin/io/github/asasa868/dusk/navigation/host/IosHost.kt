/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:13"
 * @version 0.1.0-alpha01
 * @description 按窗口宽度分栏，并提供原生容器内的返回入口。
 */
package io.github.asasa868.dusk.navigation.host

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.asasa868.dusk.navigation.controller.NavEntry

@Composable internal actual fun PlatformHost(stack: List<NavEntry>, back: () -> Boolean, entries: EntryProvider) {
    Column {
        if (stack.size > 1) BasicText("返回", Modifier.clickable { back() })
        SplitHost(stack, entries)
    }
}
