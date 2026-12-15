/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 类型化安全 JS 桥：先校验精确来源与消息结构，再解码分发；无法验证来源可关闭桥。
 */
package io.github.asasa868.dusk.webview.bridge

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.webview.core.DuskJsBridgeTransport
import io.github.asasa868.dusk.webview.core.ParsedUrl
import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** JS 侧消息信封，拒绝未知字段。 */
@Serializable
public data class WebMessage(
    public val type: String,
    public val payload: String? = null,
)

/** 兼容参考命名。 */
public typealias DuskJsMessage = WebMessage

/** 规范化网络来源，只保留协议、主机与非默认端口。 */
@JvmInline
public value class Origin(public val value: String) {
    public companion object {
        /** 解析并规范化来源；非法地址返回空。 */
        public fun parse(raw: String): Origin? = ParsedUrl.parse(raw)?.let { Origin(it.origin) }
    }
}

/** JS 桥处理结论。 */
public sealed interface BridgeResult {
    /** 已处理，可携带文本响应。 */
    public data class Handled(public val response: String? = null) : BridgeResult
    /** 来源不在白名单或桥已关闭。 */
    public data class RejectedOrigin(public val origin: String?) : BridgeResult
    /** 结构非法、未注册类型或处理器异常。 */
    public data class Malformed(public val reason: String) : BridgeResult
}

/** 类型化 JSBridge。 */
public class DuskJsBridge(
    allowedOrigins: Set<Origin> = emptySet(),
    private val handlers: Map<String, (WebMessage) -> String?> = emptyMap(),
) {
    private val origins: Set<String> = allowedOrigins.mapNotNull { Origin.parse(it.value)?.value }.toSet()
    private var transport: DuskJsBridgeTransport? = null
    private var closed: Boolean = false

    /** 是否已关闭；关闭后拒绝一切消息与发送。 */
    public val isClosed: Boolean get() = closed

    /** 允许的来源集合，已规范化。 */
    public val allowedOrigins: Set<String> get() = origins

    /** 绑定页面传输通道；桥关闭后拒绝绑定。 */
    public fun attachTransport(transport: DuskJsBridgeTransport) {
        if (!closed) this.transport = transport
    }

    /** 无法验证来源时关闭桥并断开传输。 */
    public fun close() {
        closed = true
        transport = null
    }

    /** 处理一条页面消息，来源不在白名单时绝不进入反序列化。 */
    public fun onMessage(origin: Origin, msg: String): BridgeResult {
        val normalized = Origin.parse(origin.value)?.value
        if (closed || normalized == null || normalized !in origins) return BridgeResult.RejectedOrigin(origin.value)
        if (msg.isBlank() || msg.length > MAX_MESSAGE_LENGTH) return BridgeResult.Malformed("消息为空或超过长度限制")
        val message = try {
            json.decodeFromString(WebMessage.serializer(), msg)
        } catch (_: IllegalArgumentException) {
            return BridgeResult.Malformed("消息结构非法")
        }
        if (!validType(message.type)) return BridgeResult.Malformed("消息类型非法")
        if ((message.payload?.length ?: 0) > MAX_MESSAGE_LENGTH) return BridgeResult.Malformed("负载超过长度限制")
        val handler = handlers[message.type] ?: return BridgeResult.Malformed("未注册的消息类型")
        return try {
            BridgeResult.Handled(handler(message))
        } catch (error: Throwable) {
            BridgeResult.Malformed(error.message ?: "消息处理器异常")
        }
    }

    /** 向页面发送一条结构合法的消息。 */
    public fun send(message: WebMessage): Outcome<Unit> {
        if (closed) return Outcome.Failure(DuskFailure("JS 桥已关闭", "bridge_closed"))
        if (!validType(message.type) || (message.payload?.length ?: 0) > MAX_MESSAGE_LENGTH) {
            return Outcome.Failure(DuskFailure("消息结构非法", "bridge_invalid"))
        }
        val channel = transport ?: return Outcome.Failure(DuskFailure("未连接页面传输通道", "bridge_offline"))
        return channel.send(message)
    }

    public companion object {
        /** 单条消息最大长度。 */
        public const val MAX_MESSAGE_LENGTH: Int = 65_536

        /** 规范化来源地址。 */
        public fun normalizeOrigin(origin: String): String? = Origin.parse(origin)?.value

        private val json = Json { ignoreUnknownKeys = false; explicitNulls = false; isLenient = false }
        private fun validType(type: String): Boolean = type.matches(Regex("[a-z][a-zA-Z0-9._-]{0,63}"))
    }
}
