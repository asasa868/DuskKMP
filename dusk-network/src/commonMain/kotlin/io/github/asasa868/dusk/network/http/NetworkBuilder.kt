/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:41"
 * @version 0.1.0-alpha01
 * @description 在创建前冻结观察器和配置，沿用原网络服务的请求租约，并按需向扩展观察者提供有界元数据。
 */
package io.github.asasa868.dusk.network.http

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.network.*
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.isSaved
import io.ktor.client.statement.HttpResponse
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.*
import kotlinx.coroutines.CancellationException
import kotlinx.io.readByteArray
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.JsonElement
import kotlin.time.TimeSource

/** 仅发布方法与状态，不记录地址、头或正文。 */
public fun interface NetworkObserver {
    public fun response(method: String, status: Int)

    public companion object {
        /** 未登记观察者时，客户端不安装观察插件。 */
        public val None: NetworkObserver = NetworkObserver { _, _ -> }
    }
}

/** 观察到的响应体类别；非文本类别只保留元数据。 */
public enum class NetworkBodyKind { TEXT, BINARY, COMPRESSED, EVENT_STREAM, EMPTY, TOO_LARGE, OMITTED }

/** 观察者可见的请求元数据，不含请求正文。 */
public data class NetworkRequestInfo(
    public val method: String,
    public val url: String,
    public val headers: Map<String, List<String>> = emptyMap(),
    public val bodyBytes: Long? = null,
)

/** 观察者可见的响应元数据；文本预览最多 65536 字节，超限时为空。 */
public data class NetworkResponseInfo(
    public val status: Int,
    public val headers: Map<String, List<String>> = emptyMap(),
    public val contentType: String? = null,
    public val contentEncoding: String? = null,
    public val contentLength: Long? = null,
    public val durationMillis: Long = 0,
    public val bodyKind: NetworkBodyKind = NetworkBodyKind.OMITTED,
    public val bodyBytes: Long? = null,
    public val bodyPreview: String? = null,
    public val bodyTruncated: Boolean = false,
)

/**
 * 扩展观察接口：调试等可选观察者通过 M2 观察入口获取请求、响应与有界文本预览。
 * 原有单方法观察器保持不改，未实现本接口的观察器不会收到额外回调。
 */
public interface NetworkExchangeObserver : NetworkObserver {
    /** 返回本次请求的预览上限。零表示暂停观察，恢复后仅影响新请求。 */
    public val previewLimitBytes: Int get() = 65_536
    override fun response(method: String, status: Int) {}
    /** 请求发出前回调，仅含方法、地址与头。 */
    public fun request(info: NetworkRequestInfo) {}
    /** 响应完成时回调，仅已缓存的文本响应可携带预览。 */
    public fun response(request: NetworkRequestInfo, response: NetworkResponseInfo) {}
    /** 传输层失败时回调，不携带异常正文。 */
    public fun failure(request: NetworkRequestInfo, code: String, durationMillis: Long) {}
}

private fun classify(type: String?, encoding: String?, length: Long?, limit: Int): NetworkBodyKind {
    if (encoding != null && encoding.split(',').any { it.isNotBlank() && !it.trim().equals("identity", true) }) {
        return NetworkBodyKind.COMPRESSED
    }
    val mime = type?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    if (mime == "text/event-stream") return NetworkBodyKind.EVENT_STREAM
    if (length == 0L) return NetworkBodyKind.EMPTY
    val subtype = mime.substringAfter('/', "")
    val text = mime.startsWith("text/") || subtype.endsWith("+json") || subtype.endsWith("+xml") ||
        subtype in listOf("json", "xml", "javascript", "x-www-form-urlencoded", "ndjson", "x-ndjson")
    if (!text) return NetworkBodyKind.BINARY
    if (length != null && length > limit) return NetworkBodyKind.TOO_LARGE
    return NetworkBodyKind.TEXT
}

private fun headersOf(headers: Headers): Map<String, List<String>> =
    headers.entries().associate { entry -> entry.key to entry.value.toList() }

/** 只读已缓存响应的独立通道。未知长度时多取一个字节判定超限，不拆分或消费业务流。 */
@OptIn(io.ktor.utils.io.InternalAPI::class)
private suspend fun HttpResponse.observation(limit: Int, duration: Long): NetworkResponseInfo {
    val type = headers[HttpHeaders.ContentType]
    val encoding = headers.getAll(HttpHeaders.ContentEncoding)?.joinToString(",")
    val length = headers[HttpHeaders.ContentLength]?.toLongOrNull()?.takeIf { it >= 0 }
    val kind = classify(type, encoding, length, limit)
    val metadata = NetworkResponseInfo(
        status = status.value, headers = headersOf(headers), contentType = type, contentEncoding = encoding,
        contentLength = length, durationMillis = duration, bodyKind = kind, bodyBytes = length,
        bodyTruncated = kind == NetworkBodyKind.TOO_LARGE,
    )
    if (kind != NetworkBodyKind.TEXT) return metadata
    if (!isSaved) return metadata.copy(bodyKind = NetworkBodyKind.OMITTED)
    val bytes = rawContent.readBuffer(limit + 1).readByteArray()
    if (bytes.size > limit) return metadata.copy(bodyKind = NetworkBodyKind.TOO_LARGE, bodyTruncated = true)
    if (bytes.isEmpty()) return metadata.copy(bodyKind = NetworkBodyKind.EMPTY, bodyBytes = 0L)
    val text = try {
        bytes.decodeToString(throwOnInvalidSequence = true)
    } catch (_: Exception) {
        return metadata.copy(bodyKind = NetworkBodyKind.BINARY, bodyBytes = bytes.size.toLong())
    }
    if ('\u0000' in text) return metadata.copy(bodyKind = NetworkBodyKind.BINARY, bodyBytes = bytes.size.toLong())
    return metadata.copy(bodyPreview = text, bodyBytes = bytes.size.toLong())
}

/** 观察器异常不能改变业务请求的结果，协程取消仍向上游传递。 */
private inline fun <T> observeSafely(block: () -> T): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}

public class NetworkBuilder(public var configuration: NetworkConfiguration) {
    public constructor(baseUrl: String) : this(NetworkConfiguration(baseUrl))
    public var observerFactory: (() -> NetworkObserver)? = null

    public fun build(): NetworkConfiguration {
        val snapshot = configuration.copy()
        val factory = observerFactory
        val result = if (factory == null) snapshot else snapshot.copy(configureClient = {
            snapshot.configureClient?.invoke(this)
            val observer = factory()
            if (observer !== NetworkObserver.None) install(createClientPlugin("DuskResponseObserver") {
                if (observer !is NetworkExchangeObserver) {
                    onResponse { response -> observer.response(response.call.request.method.value, response.status.value) }
                } else {
                    // 发送阶段已应用地址覆盖与正文转换，按本次请求冻结开关和预览上限。
                    on(Send) { request ->
                        val limit = observeSafely { observer.previewLimitBytes.coerceIn(0, 65_536) } ?: 0
                        if (limit == 0) return@on proceed(request)
                        val info = NetworkRequestInfo(
                            request.method.value, request.url.build().toString(), headersOf(request.headers.build()),
                            (request.body as? OutgoingContent)?.contentLength ?: request.headers[HttpHeaders.ContentLength]?.toLongOrNull(),
                        )
                        observeSafely { observer.request(info) }
                        val mark = TimeSource.Monotonic.markNow()
                        val call = try {
                            proceed(request)
                        } catch (error: Exception) {
                            if (error !is CancellationException) observeSafely {
                                observer.failure(info, "network_error", mark.elapsedNow().inWholeMilliseconds)
                            }
                            throw error
                        }
                        observeSafely {
                            observer.response(call.request.method.value, call.response.status.value)
                            if (observer.previewLimitBytes > 0) {
                                observer.response(info, call.response.observation(limit, mark.elapsedNow().inWholeMilliseconds))
                            }
                        }
                        call
                    }
                }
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
