/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:27"
 * @version 0.1.0-alpha01
 * @description 强类型页面和可持久化的网页目的地。
 */
package io.github.asasa868.dusk.navigation.route

import io.github.asasa868.dusk.navigation.h5.ExternalPolicy
import io.github.asasa868.dusk.navigation.h5.httpsHost
import kotlinx.serialization.*
import kotlinx.serialization.json.JsonObject

/** 栈只接收已知类型，业务页面通过显式解码器构造。 */
@Serializable
public sealed class DuskRoute {
    /** 用于查找栈项的稳定页面标识。 */
    public abstract val key: String

    /** 默认根页。 */
    @Serializable @SerialName("home")
    public data object Home : DuskRoute() { override val key: String get() = "home" }

    /** 带结构化参数的业务页面。 */
    @Serializable @SerialName("page")
    public data class Page(override val key: String, public val params: JsonObject? = null) : DuskRoute() {
        init { require(validId(key)) }
    }

    /** 仅保存目的地数据，实际容器还须校验宿主许可。 */
    @Serializable @SerialName("web")
    public data class Web(public val url: String, public val policy: ExternalPolicy) : DuskRoute() {
        init { require(httpsHost(url) != null) }
        override val key: String get() = "web"
    }
}

internal fun validId(value: String): Boolean = value.length in 1..128 &&
    value.all { it.isLetterOrDigit() || it in "._-" } && value != "." && value != ".."
