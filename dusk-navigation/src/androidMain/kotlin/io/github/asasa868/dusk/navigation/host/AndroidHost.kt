/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:13"
 * @version 0.1.0-alpha01
 * @description 自适应场景仅投影页面，返回操作交给导航控制器。
 */
package io.github.asasa868.dusk.navigation.host

import androidx.compose.material3.adaptive.navigation3.*
import androidx.compose.runtime.Composable
import androidx.navigation3.ui.NavDisplay
import io.github.asasa868.dusk.navigation.controller.NavEntry

@OptIn(androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi::class)
@Composable internal actual fun PlatformHost(stack: List<NavEntry>, back: () -> Boolean, entries: EntryProvider) {
    NavDisplay(
        backStack = stack,
        onBack = { back() },
        sceneStrategies = listOf(rememberListDetailSceneStrategy<NavEntry>()),
        entryProvider = { item ->
            androidx.navigation3.runtime.NavEntry(item, contentKey = item.id,
                metadata = if (item.id == stack.first().id) ListDetailSceneStrategy.listPane()
                    else ListDetailSceneStrategy.detailPane(),
            ) { entries(it) }
        },
    )
}
