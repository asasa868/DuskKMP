/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/14
 * @version 0.1.0-alpha01
 * @description 原生客户端按请求地址匹配会话并保留仅主机标志。
 */
package io.github.asasa868.dusk.session.cookie

import io.github.asasa868.dusk.core.Outcome
import io.ktor.http.CookieEncoding
import io.ktor.util.date.GMTDate
import okhttp3.*
import com.google.common.net.InternetDomainName

internal actual val browserManaged: Boolean = false
internal actual fun managed(path: String): Outcome<ManagedSession> =
    Outcome.Unsupported("session.managed", "当前宿主使用应用加密仓")

internal actual fun allowedDomain(domain: String): Boolean =
    InternetDomainName.isValid(domain) && InternetDomainName.from(domain).isUnderPublicSuffix

/** 借用会话仓，客户端回调只访问内存。 */
public fun CookieSession.cookieJar(): CookieJar = object : CookieJar {
    override fun loadForRequest(url: HttpUrl): List<Cookie> = this@cookieJar.loadForRequest(url.toString()).map { source ->
        Cookie.Builder().apply {
            name(source.name)
            value(source.value)
            source.domain?.let { domain(it) } ?: hostOnlyDomain(url.host)
            path(source.path ?: "/")
            source.expires?.let { expiresAt(it.timestamp) }
            if (source.secure) secure()
            if (source.httpOnly) httpOnly()
        }.build()
    }
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        this@cookieJar.saveFromResponse(url.toString(), cookies.filter { !it.hostOnly || it.domain == url.host }.map {
            io.ktor.http.Cookie(it.name, it.value, CookieEncoding.RAW,
                expires = if (it.persistent) GMTDate(it.expiresAt) else null,
                domain = it.domain.takeUnless { _ -> it.hostOnly }, path = it.path, secure = it.secure, httpOnly = it.httpOnly)
        })
    }
}
