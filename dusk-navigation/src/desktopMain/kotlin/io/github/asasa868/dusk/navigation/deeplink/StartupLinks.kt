/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:29"
 * @version 0.1.0-alpha01
 * @description 只消费首个已识别的启动地址。
 */
package io.github.asasa868.dusk.navigation.deeplink

import io.github.asasa868.dusk.core.system.UriRouters

/** 普通启动选项不当作页面地址。 */
public fun UriRouters.handleArguments(args: Array<String>): Boolean = args.any { it.startsWith("dusk://") && dispatch(it) }
