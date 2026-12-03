package io.github.asasa868.dusk.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.StateFlow

/** 将 Dusk 状态流收集为 Compose 可观察状态，并立即提供 StateFlow 当前值。 */
@Composable
public fun <Value> StateFlow<Value>.collectAsDuskState(): State<Value> = collectAsState()
