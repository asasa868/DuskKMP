/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:41"
 * @version 0.1.0-alpha01
 * @description 使用系统网络会话创建苹果平台客户端。
 */
package io.github.asasa868.dusk.network

import io.ktor.client.*
import io.ktor.client.engine.darwin.Darwin

internal actual fun platformHttpClient(configure: HttpClientConfig<*>.() -> Unit): HttpClient = HttpClient(Darwin, configure)
