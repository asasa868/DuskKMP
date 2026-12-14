/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:41"
 * @version 0.1.0-alpha01
 * @description 在创建前冻结观察器和配置，沿用原网络服务的请求租约。
 */
package io.github.asasa868.dusk.network.http

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.network.*
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.JsonElement

/** 仅发布方法与状态，不记录地址、头或正文。 */
public fun interface NetworkObserver { public fun response(method: String, status: Int) }

public class NetworkBuilder(public var configuration: NetworkConfiguration) {
    public constructor(baseUrl: String) : this(NetworkConfiguration(baseUrl))
    public var observerFactory: (() -> NetworkObserver)? = null

    public fun build(): NetworkConfiguration {
        val snapshot = configuration.copy()
        val factory = observerFactory
        val result = if (factory == null) snapshot else snapshot.copy(configureClient = {
            snapshot.configureClient?.invoke(this)
            val observer = factory()
            install(createClientPlugin("DuskResponseObserver") {
                onResponse { response -> observer.response(response.call.request.method.value, response.status.value) }
            })
        })
        Network.validate(result)
        return result
    }
}

public class Request(
    public val path: String, public val method: HttpMethod = HttpMethod.Get,
    public val headers: Headers = Headers.Empty, public val body: ByteArray? = null,
    public val envelope: EnvelopeCodec? = null,
)

internal fun HttpRequestBuilder.applyRequest(req: Request) {
    method = req.method
    headers.appendAll(req.headers)
    req.body?.let { setBody(it.copyOf()) }
}

/** 普通请求使用相对路径，事件流与传输由各自借用的客户端解析地址。 */
public suspend fun <T> DuskNetwork.execute(req: Request, codec: DeserializationStrategy<T>): HttpResult<T> = try {
    if (req.envelope == null) HttpResult.Success(get(req.path, codec) { applyRequest(req) })
    else req.envelope.decode(get(req.path, JsonElement.serializer()) { applyRequest(req) }, codec)
} catch (error: NetworkException) {
    if (error.failure.category == FailureCategory.DECODING) HttpResult.SerializationFailure(error.failure)
    else HttpResult.NetworkFailure(error.failure)
}
