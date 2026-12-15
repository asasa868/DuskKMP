/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 按实际地址读写会话，拒绝公共后缀。
 */
package io.github.asasa868.dusk.session.cookie

import io.github.asasa868.dusk.core.Outcome
import com.google.common.net.InternetDomainName
import io.ktor.client.plugins.cookies.CookiesStorage
import io.ktor.http.*

internal actual val browserManaged: Boolean = false
internal actual fun managed(path: String): Outcome<ManagedSession> =
    Outcome.Unsupported("session.managed", "当前宿主使用应用加密仓")

internal actual fun allowedDomain(domain: String): Boolean =
    InternetDomainName.isValid(domain) && InternetDomainName.from(domain).isUnderPublicSuffix

/** 客户端借用应用仓，仓的关闭由宿主负责。 */
public fun CookieSession.cookiesStorage(): CookiesStorage = object : CookiesStorage {
    override suspend fun get(requestUrl: Url): List<Cookie> = loadForRequest(requestUrl.toString())
    override suspend fun addCookie(requestUrl: Url, cookie: Cookie) {
        saveFromResponse(requestUrl.toString(), listOf(cookie))
    }
    override fun close(): Unit = Unit
}
