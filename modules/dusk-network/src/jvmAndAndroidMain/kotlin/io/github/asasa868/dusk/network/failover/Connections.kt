/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:47"
 * @version 0.1.0-alpha01
 * @description 仅识别套接字的明确连接、解析与超时异常。
 */
package io.github.asasa868.dusk.network.failover

import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

internal actual fun connectionFailure(error: Throwable): Boolean =
    error is ConnectException || error is UnknownHostException || error is SocketTimeoutException
