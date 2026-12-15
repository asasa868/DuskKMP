/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:29"
 * @version 0.1.0-alpha01
 * @description 逐段比较固定路径和具名参数，禁止路径歧义。
 */
package io.github.asasa868.dusk.navigation.deeplink

import io.github.asasa868.dusk.navigation.route.*

/** 仅允许站内协议和完整的独立参数段。 */
public class DuskDeepLink(public val pattern: String, private val decode: (Map<String, String>) -> DuskRoute) {
    private val tokens = requireNotNull(segments(pattern, true))
    init {
        val names = tokens.filter { it.startsWith('{') }
        require(names.distinct().size == names.size)
    }
    /** 不匹配或解码失败返回空。 */
    public fun match(uri: String): DuskRoute? {
        val parts = segments(uri, false) ?: return null
        if (parts.size != tokens.size) return null
        val args = mutableMapOf<String, String>()
        for ((index, token) in tokens.withIndex()) {
            if (token.startsWith('{')) args[token.drop(1).dropLast(1)] = parts[index]
            else if (token != parts[index]) return null
        }
        return try { decode(args) } catch (_: IllegalArgumentException) { null }
    }
}

private fun segments(uri: String, pattern: Boolean): List<String>? {
    if (!uri.startsWith("dusk://") || uri.length > 2048) return null
    val parts = uri.drop(7).split('/')
    return parts.takeIf { list -> list.withIndex().all { (index, value) ->
        validId(value) || (index > 0 && pattern && value.startsWith('{') && value.endsWith('}') &&
            validId(value.drop(1).dropLast(1)))
    } }
}
