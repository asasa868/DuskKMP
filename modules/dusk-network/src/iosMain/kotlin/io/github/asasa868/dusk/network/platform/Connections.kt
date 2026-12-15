/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:47"
 * @version 0.1.0-alpha01
 * @description 根据系统网络错误域及错误码识别连接失败。
 */
package io.github.asasa868.dusk.network.failover

import kotlinx.cinterop.ObjCErrorException
import platform.Foundation.*

internal actual fun connectionFailure(error: Throwable): Boolean {
    val cause = (error as? ObjCErrorException)?.error ?: return false
    return cause.domain == NSURLErrorDomain && cause.code in setOf(-1001L, -1003L, -1004L, -1006L)
}
