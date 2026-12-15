/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:11"
 * @version 0.1.0-alpha01
 * @description 默认分发不链接调试模块，忽略调试入口请求。
 */
package io.github.asasa868.dusk.samples.compose

import androidx.compose.runtime.Composable

@Composable
fun debugHostPanel(browser: Boolean, complete: () -> Unit): Boolean = false
