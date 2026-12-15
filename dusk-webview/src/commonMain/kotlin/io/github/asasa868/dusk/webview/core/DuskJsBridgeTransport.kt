/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 定义桥到页面方向的传输通道，由各平台实现受限发送。
 */
package io.github.asasa868.dusk.webview.core

import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.webview.bridge.WebMessage

/** 桥到页面的单向发送通道。 */
public interface DuskJsBridgeTransport {
    /** 发送一条结构合法的消息，失败返回统一错误。 */
    public fun send(message: WebMessage): Outcome<Unit>
}
