/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:27"
 * @version 0.1.0-alpha01
 * @description 限制网页目的地的协议和主机语法。
 */
package io.github.asasa868.dusk.navigation.h5

import io.github.asasa868.dusk.navigation.route.DuskRoute

/** 宿主遇到外部地址时的处理策略。 */
public enum class ExternalPolicy { BLOCK, OPEN_EXTERNAL }
/** 网页路由的数据入口。 */
public typealias DuskH5Route = DuskRoute.Web

internal fun validHost(host: String): Boolean = host.length in 1..253 && host.split('.').all { label ->
    label.length in 1..63 && label.first() != '-' && label.last() != '-' &&
        label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
}

internal fun httpsHost(url: String): String? {
    if (!url.startsWith("https://") || url.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    return url.drop(8).takeWhile { it !in "/?#" }.lowercase().takeIf(::validHost)
}
