/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:13"
 * @version 0.1.0-alpha01
 * @description 按可用宽度投影同一导航栈，页面状态以栈项身份隔离。
 */
package io.github.asasa868.dusk.navigation.host

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.asasa868.dusk.navigation.controller.*
import io.github.asasa868.dusk.navigation.route.DuskRoute

public typealias EntryProvider = @Composable (NavEntry) -> Unit

@Composable public fun rememberDuskNavController(root: DuskRoute): DuskNavController {
    val scope = rememberCoroutineScope()
    return remember(root, scope) { DuskNavController(scope, root) }
}

@Composable public fun DuskNavHost(controller: DuskNavController, entries: EntryProvider) {
    val stack by controller.stack.collectAsState()
    PlatformHost(stack, controller::pop, entries)
}

@Composable internal expect fun PlatformHost(stack: List<NavEntry>, back: () -> Boolean, entries: EntryProvider)

internal fun panes(stack: List<NavEntry>, width: Float): List<NavEntry> =
    if (width >= 840 && stack.size > 1) listOf(stack.first(), stack.last()) else listOf(stack.last())

@Composable internal fun SplitHost(stack: List<NavEntry>, entries: EntryProvider) {
    val holder = rememberSaveableStateHolder()
    val ids = remember { mutableSetOf<String>() }
    SideEffect {
        val next = stack.map { it.id }.toSet()
        (ids - next).forEach(holder::removeState)
        ids.retainAll(next)
        ids.addAll(next)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val visible = panes(stack, maxWidth.value)
        Row(Modifier.fillMaxSize()) {
            visible.forEach { entry -> key(entry.id) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    holder.SaveableStateProvider(entry.id) { entries(entry) }
                }
            } }
        }
    }
}
