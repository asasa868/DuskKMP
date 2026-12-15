/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 14:25"
 * @version 0.1.0-alpha01
 * @description 经 M2 观察接口接收请求元数据，脱敏分类后写入有界记录缓冲。
 */
package io.github.asasa868.dusk.network.http

import io.github.asasa868.dusk.debug.network.DuskNetworkRecord
import io.github.asasa868.dusk.debug.network.RecordBuffer
import io.github.asasa868.dusk.debug.network.Redaction

/** 调试网络观察器；仅在启用且已被启动期绑定时写入记录。 */
public class DuskNetworkDebugInterceptor internal constructor(
    private val buffer: RecordBuffer,
    private val previewBytes: Int,
    private val captureActive: () -> Boolean,
    private val nowMillis: () -> Long,
) : NetworkExchangeObserver {
    init { require(previewBytes in 1..65_536) { "预览字节必须在 1 到 65536 之间" } }

    override val previewLimitBytes: Int get() = if (captureActive()) previewBytes else 0

    override fun response(request: NetworkRequestInfo, response: NetworkResponseInfo) {
        if (!captureActive()) return
        val bodyBytes = response.bodyBytes ?: response.contentLength
        val raw = response.bodyPreview
        var preview: String? = null
        val kind = when (response.bodyKind) {
            NetworkBodyKind.TEXT -> when {
                response.bodyTruncated || (bodyBytes ?: 0) > previewBytes ||
                    (response.contentLength ?: 0) > previewBytes -> "over_limit"
                raw == null -> "omitted"
                raw.length > previewBytes || raw.encodeToByteArray().size > previewBytes -> "over_limit"
                else -> {
                    val safe = Redaction.text(raw, response.contentType)
                    when {
                        safe == null -> "omitted"
                        safe.encodeToByteArray().size > previewBytes -> "over_limit"
                        else -> {
                            preview = safe
                            "text"
                        }
                    }
                }
            }
            NetworkBodyKind.BINARY -> "binary"
            NetworkBodyKind.COMPRESSED -> "compressed"
            NetworkBodyKind.EVENT_STREAM -> "event_stream"
            NetworkBodyKind.EMPTY -> "empty"
            NetworkBodyKind.TOO_LARGE -> "over_limit"
            NetworkBodyKind.OMITTED -> "omitted"
        }
        buffer.addIf(DuskNetworkRecord(
            method = request.method.uppercase(),
            url = Redaction.url(request.url),
            status = response.status,
            durationMillis = response.durationMillis,
            contentType = response.contentType?.let(Redaction::mediaType),
            contentEncoding = response.contentEncoding?.let(Redaction::encoding),
            requestHeaders = Redaction.headers(request.headers),
            responseHeaders = Redaction.headers(response.headers),
            requestBytes = request.bodyBytes,
            responseBytes = bodyBytes,
            bodyKind = kind,
            preview = preview,
            timestampMillis = nowMillis(),
        ), captureActive)
    }

    override fun failure(request: NetworkRequestInfo, code: String, durationMillis: Long) {
        if (!captureActive()) return
        buffer.addIf(DuskNetworkRecord(
            method = request.method.uppercase(),
            url = Redaction.url(request.url),
            status = 0,
            durationMillis = durationMillis,
            requestHeaders = Redaction.headers(request.headers),
            requestBytes = request.bodyBytes,
            bodyKind = "omitted",
            error = "network_error",
            timestampMillis = nowMillis(),
        ), captureActive)
    }
}
