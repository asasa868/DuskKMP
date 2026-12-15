/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:29"
 * @version 0.1.0-alpha01
 * @description 苹果宿主将系统打开的地址交给同一注册表。
 */
package io.github.asasa868.dusk.navigation.platform

import io.github.asasa868.dusk.core.system.UriRouters
import platform.Foundation.NSURL

/** 由场景打开地址回调调用。 */
public fun UriRouters.openUrl(url: NSURL): Boolean = url.absoluteString?.let(::dispatch) == true
