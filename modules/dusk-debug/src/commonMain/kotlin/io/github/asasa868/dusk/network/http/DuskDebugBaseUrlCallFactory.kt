/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:28"
 * @version 0.1.0-alpha01
 * @description 按调试覆盖地址重写后续请求目标，不绕过网页跨域检查。
 */
package io.github.asasa868.dusk.network.http

import io.github.asasa868.dusk.network.HttpClientFactory
import io.github.asasa868.dusk.network.createPlatformHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.http.Url
import io.ktor.http.encodedPath

/** 调试底板地址工厂；每次请求开始时读取当前覆盖值。 */
public class DuskDebugBaseUrlCallFactory(
    private val baseUrl: () -> String?,
    private val originalBaseUrl: String,
    private val delegate: HttpClientFactory = ::createPlatformHttpClient,
) : HttpClientFactory {
    override fun invoke(configure: HttpClientConfig<*>.() -> Unit): HttpClient = delegate {
        configure()
        install(createClientPlugin("DuskDebugBaseUrl") {
            onRequest { request, _ ->
                val target = baseUrl()?.takeIf { it.isNotBlank() } ?: return@onRequest
                rewrite(request, originalBaseUrl, target)
            }
        })
    }
}

private fun rewrite(request: HttpRequestBuilder, original: String, target: String) {
    val targetUrl = runCatching { Url(target) }.getOrNull() ?: return
    val originalBase = runCatching { Url(original) }.getOrNull()
    val current = request.url
    val basePath = originalBase?.encodedPath?.trimEnd('/').orEmpty()
    val relative = if (basePath.isNotEmpty() && current.encodedPath.startsWith(basePath)) {
        current.encodedPath.removePrefix(basePath)
    } else current.encodedPath
    val prefix = targetUrl.encodedPath.trimEnd('/')
    val combined = prefix + "/" + relative.trimStart('/')
    current.protocol = targetUrl.protocol
    current.host = targetUrl.host
    current.port = targetUrl.port
    current.encodedPath = if (combined.startsWith("/")) combined else "/$combined"
}
