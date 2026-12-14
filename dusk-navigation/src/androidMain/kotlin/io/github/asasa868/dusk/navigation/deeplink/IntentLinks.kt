/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:29"
 * @version 0.1.0-alpha01
 * @description 仅将查看动作交给宿主路由表。
 */
package io.github.asasa868.dusk.navigation.deeplink

import android.content.Intent
import io.github.asasa868.dusk.core.system.UriRouters

/** 处理冷启动或新到的查看请求。 */
public fun UriRouters.handleIntent(intent: Intent): Boolean =
    intent.action == Intent.ACTION_VIEW && intent.dataString?.let(::dispatch) == true
