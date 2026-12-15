/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:20"
 * @version 0.1.0-alpha01
 * @description 在记录进入缓冲前统一脱敏请求地址、头与正文预览，并限制预览字节数。
 */
package io.github.asasa868.dusk.debug.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal object Redaction {
    private val sensitiveTokens = listOf(
        "password", "passwd", "pwd", "secret", "token", "credential", "cookie", "session",
        "authorization", "apikey", "privatekey", "phone", "email", "idcard", "ssn",
    )
    private val mediaPattern = Regex("[a-zA-Z0-9.+_-]+/[a-zA-Z0-9.+_-]+")
    private val encodings = setOf("identity", "gzip", "deflate", "br", "zstd", "compress")
    private val bearer = Regex("""\b(?:bearer|basic)\s+\S+""", RegexOption.IGNORE_CASE)
    private val mask = JsonPrimitive("***")

    fun sensitive(name: String): Boolean {
        val normalized = name.lowercase().filter { it.isLetterOrDigit() }
        return sensitiveTokens.any { normalized.contains(it) }
    }

    fun mediaType(value: String): String = value.substringBefore(';').trim()
        .takeIf { it.length <= 128 && mediaPattern.matches(it) } ?: "***"

    fun encoding(value: String): String = value.split(',').take(8).joinToString(", ") {
        it.trim().lowercase().takeIf { name -> name in encodings } ?: "***"
    }

    // 自定义头、重定向地址和来源地址均可能携带凭据，只保留已知安全字段的值。
    fun headers(values: Map<String, List<String>>): Map<String, List<String>> = values.entries.asSequence()
        .take(64).associate { (name, items) ->
            val safe = when (name.lowercase()) {
                "accept", "content-type" -> items.take(8).map(::mediaType)
                "accept-encoding", "content-encoding" -> items.take(8).map(::encoding)
                "content-length" -> items.take(1).map { it.toLongOrNull()?.toString() ?: "***" }
                else -> listOf("***")
            }
            truncate(name, 128) to safe
        }

    /** 隐藏凭据、片段与查询值。无等号的查询项也可能直接是凭据。 */
    fun url(raw: String): String {
        val address = raw.substringBefore('#')
        val base = address.substringBefore('?')
        val scheme = base.indexOf("://")
        val start = when {
            scheme >= 0 -> scheme + 3
            base.startsWith("//") -> 2
            else -> 0
        }
        val rest = base.substring(start)
        val host = rest.substringBefore('/').substringAfterLast('@')
        val path = rest.substringAfter('/', "").split('/').joinToString("/") { part ->
            if ('=' in part) part.substringBefore('=') + "=***" else part
        }
        val safe = base.take(start) + host + if ('/' in rest) "/$path" else ""
        if ('?' !in address) return truncate(safe, 2048)
        val query = address.substringAfter('?').split('&').joinToString("&") { part ->
            if ('=' in part) part.substringBefore('=') + "=***" else "***"
        }
        return truncate("$safe?$query", 2048)
    }

    /** 结构化内容按字段递归处理。解析失败时放弃预览，避免原文回退。 */
    fun text(value: String, contentType: String? = null): String? {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        val first = value.firstOrNull { !it.isWhitespace() }
        if (first == '{' || first == '[' || mime.endsWith("/json") || mime.endsWith("+json")) {
            return try {
                sanitize(Json.parseToJsonElement(value), 0).toString()
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        if (mime == "application/x-www-form-urlencoded") {
            return value.split('&').joinToString("&") { part ->
                if ('=' in part) part.substringBefore('=') + "=***" else "***"
            }
        }
        return plain(value)
    }

    private fun sanitize(element: JsonElement, depth: Int): JsonElement {
        if (depth > 32) return mask
        return when (element) {
            is JsonObject -> JsonObject(element.mapValues { (name, child) ->
                if (sensitive(name)) mask else sanitize(child, depth + 1)
            })
            is JsonArray -> JsonArray(element.map { sanitize(it, depth + 1) })
            is JsonPrimitive -> if (element.isString) JsonPrimitive(plain(element.content)) else element
        }
    }

    private fun plain(value: String): String = when {
        sensitive(value) || bearer.containsMatchIn(value) -> "***"
        value.startsWith("https://", true) || value.startsWith("http://", true) -> url(value)
        else -> value
    }

    /** 截断点若落在多字节字符内部，回退到该字符起点。 */
    fun truncate(value: String, maxBytes: Int): String {
        val bytes = value.encodeToByteArray()
        if (bytes.size <= maxBytes) return value
        var end = maxBytes
        while (end > 0 && (bytes[end].toInt() and 0xc0) == 0x80) end--
        return bytes.decodeToString(endIndex = end)
    }
}
