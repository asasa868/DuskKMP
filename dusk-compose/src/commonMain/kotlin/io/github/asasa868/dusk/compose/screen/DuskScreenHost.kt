/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:20"
 * @version 0.1.0-alpha01
 * @description 仅在页面活动期间收集状态与事件，回调更新不重启收集。
 */
package io.github.asasa868.dusk.compose.screen

import androidx.compose.runtime.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.*
import kotlinx.coroutines.flow.*

internal class PageExposure {
    private val keys = mutableSetOf<String>()
    fun visit(key: String, report: (String) -> Unit) {
        require(key.isNotBlank())
        if (keys.add(key)) report(key)
    }
}

@Composable public fun <S, E> DuskScreenHost(
    state: StateFlow<S>, effects: Flow<E>, onEffect: (E) -> Unit,
    pageKey: String? = null, onExposure: (String) -> Unit = {}, content: @Composable (S) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val value by state.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    val callback by rememberUpdatedState(onEffect)
    val report by rememberUpdatedState(onExposure)
    val exposure = remember { PageExposure() }
    LaunchedEffect(lifecycle, effects) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { effects.collect { callback(it) } }
    }
    LaunchedEffect(lifecycle, pageKey) {
        if (pageKey != null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { exposure.visit(pageKey, report) }
    }
    content(value)
}
