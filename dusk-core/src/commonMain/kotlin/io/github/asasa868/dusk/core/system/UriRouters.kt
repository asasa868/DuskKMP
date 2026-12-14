package io.github.asasa868.dusk.core.system

import io.github.asasa868.dusk.core.DuskResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** 返回真值表示消费该站内链接。 */
public fun interface UriRouter { public fun handle(uri: String): Boolean }

/** 每个宿主拥有独立路由表，按注册顺序分发。 */
public class UriRouters {
    private class Entry(val router: UriRouter)
    private val routers = MutableStateFlow<List<Entry>>(emptyList())

    /** 每个注册句柄只移除自己的条目。 */
    public fun register(router: UriRouter): DuskResource {
        val entry = Entry(router)
        routers.update { it + entry }
        return object : DuskResource {
            override suspend fun close() { routers.update { it - entry } }
        }
    }

    /** 仅允许带目标的框架链接和安全网页链接。 */
    public fun dispatch(uri: String): Boolean {
        val scheme = uri.substringBefore("://", "").lowercase()
        if (scheme != "dusk" && scheme != "https") return false
        val target = uri.substringAfter("://")
        if (target.isEmpty() || target.first() in "/?#" || target.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return false
        return routers.value.any { it.router.handle(uri) }
    }

    /** 当前有效注册数。 */
    public fun size(): Int = routers.value.size
}
