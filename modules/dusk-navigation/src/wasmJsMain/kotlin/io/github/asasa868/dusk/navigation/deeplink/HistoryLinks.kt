/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:29"
 * @version 0.1.0-alpha01
 * @description 浏览器同源路径映射为站内地址并释放历史监听。
 */
package io.github.asasa868.dusk.navigation.deeplink

import io.github.asasa868.dusk.core.DuskResource
import io.github.asasa868.dusk.core.system.UriRouters
import kotlin.js.JsAny

private fun pathName(): String = js("location.pathname")
private fun pushPath(path: String): Unit = js("history.pushState(null, '', path)")
private fun listen(callback: () -> Unit): JsAny = js("(() => { addEventListener('popstate',callback); return () => removeEventListener('popstate',callback); })()")
private fun stop(handle: JsAny): Unit = js("handle()")

/** 只接受根相对地址，拒绝协议相对跳转和路径穿越。 */
public fun UriRouters.openPath(path: String, push: Boolean = true): Boolean {
    if (!path.startsWith('/') || path.startsWith("//") || !dispatch("dusk://" + path.drop(1))) return false
    if (push) pushPath(path)
    return true
}

/** 处理当前文档与前进后退事件，关闭句柄后移除监听。 */
public fun UriRouters.bindHistory(): DuskResource {
    val listener = listen { openPath(pathName(), false) }
    openPath(pathName(), false)
    return object : DuskResource {
        override suspend fun close() { stop(listener) }
    }
}
