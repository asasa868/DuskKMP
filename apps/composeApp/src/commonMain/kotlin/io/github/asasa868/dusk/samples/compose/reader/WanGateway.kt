/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/16
 * @version 0.1.0-alpha02
 * @description 阅读接口的参数编译、真实网络适配、业务信封与失败边界。
 */
package io.github.asasa868.dusk.samples.compose.reader

import io.github.asasa868.dusk.core.FailureCategory
import io.github.asasa868.dusk.network.DuskNetwork
import io.github.asasa868.dusk.network.NetworkException
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.setBody
import io.ktor.http.HttpMethod
import io.ktor.http.Parameters
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** 编译后的请求把路径、查询与表单分开，禁止隐式参数注入。 */
internal data class WanRequest(
    val path: String,
    val method: HttpMethod,
    val query: Map<String, String> = emptyMap(),
    val form: Map<String, String> = emptyMap(),
)

/** 原始响应保留实际状态码，测试可在此边界注入可控响应。 */
internal data class WanResponse(val status: Int, val body: String)

/** 传输边界不持有页面状态，取消异常必须向上传播。 */
internal fun interface WanTransport {
    suspend fun send(request: WanRequest): WanResponse
}

/** 页面只展示稳定失败文案，不展示响应正文或异常中的凭据。 */
internal sealed interface WanResult {
    data class Success(val data: JsonElement) : WanResult
    data class Failure(
        val kind: Kind,
        val message: String,
        val httpStatus: Int? = null,
        val businessCode: Int? = null,
    ) : WanResult
    enum class Kind { ARGUMENT, HTTP, BUSINESS, SESSION, DECODING, TIMEOUT, TRANSPORT, UNAVAILABLE }
}

/** 按固定契约执行请求；业务失败、空数据与取消保持不同语义。 */
internal class WanGateway(private val transport: WanTransport) {
    constructor(network: DuskNetwork) : this(WanTransport { request ->
        val data = network.get(request.path, JsonElement.serializer()) {
            method = request.method
            request.query.forEach { (key, value) -> url.parameters.append(key, value) }
            if (request.method == HttpMethod.Post) {
                setBody(FormDataContent(Parameters.build {
                    request.form.forEach { (key, value) -> append(key, value) }
                }))
            }
        }
        WanResponse(200, data.toString())
    })

    /** 参数错误在发送前拒绝，不能以无效请求触发服务器写操作。 */
    suspend fun execute(endpoint: WanEndpoint, params: Params = emptyMap()): WanResult {
        val request = try { compileRequest(endpoint, params) } catch (_: IllegalArgumentException) {
            return WanResult.Failure(WanResult.Kind.ARGUMENT, "请检查必填内容与数字格式")
        }
        return send(request, endpoint.nullable)
    }

    /** 动态只读入口只允许契约中的公共读取路径，不接受跳转地址或会话写操作。 */
    suspend fun get(path: String): WanResult {
        val allowed = WanEndpoint.entries.any { endpoint ->
            endpoint.method == HttpMethod.Get && endpoint != WanEndpoint.logout &&
                !endpoint.path.startsWith("lg/") && !endpoint.path.contains("/lg/") &&
                Regex(endpoint.path.replace("{page}", "[0-9]+").replace("{id}", "[0-9]+")).matches(path)
        }
        if (!allowed) return WanResult.Failure(WanResult.Kind.ARGUMENT, "仅允许阅读服务内的公共只读路径")
        return send(WanRequest(path, HttpMethod.Get), nullable = false)
    }

    private suspend fun send(request: WanRequest, nullable: Boolean): WanResult = try {
        val response = transport.send(request)
        if (response.status !in 200..299) {
            WanResult.Failure(WanResult.Kind.HTTP, "服务暂时不可用，请稍后再试", httpStatus = response.status)
        } else {
            decode(response.body, nullable)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: NetworkException) {
        val kind = when (error.failure.category) {
            FailureCategory.HTTP -> WanResult.Kind.HTTP
            FailureCategory.TIMEOUT -> WanResult.Kind.TIMEOUT
            FailureCategory.DECODING -> WanResult.Kind.DECODING
            FailureCategory.PLATFORM_UNSUPPORTED -> WanResult.Kind.UNAVAILABLE
            else -> WanResult.Kind.TRANSPORT
        }
        WanResult.Failure(kind, when (kind) {
            WanResult.Kind.TIMEOUT -> "请求超时，请重试"
            WanResult.Kind.DECODING -> "服务数据格式异常"
            WanResult.Kind.UNAVAILABLE -> "当前平台尚未配置此能力"
            else -> "网络请求失败，请检查连接及服务配置"
        }, httpStatus = error.failure.code.removePrefix("http_").toIntOrNull())
    }

    private fun decode(body: String, nullable: Boolean): WanResult {
        val envelope = try { Json.parseToJsonElement(body) as? JsonObject }
        catch (_: SerializationException) { null }
        catch (_: IllegalArgumentException) { null }
        if (envelope == null) return WanResult.Failure(WanResult.Kind.DECODING, "服务数据格式异常")
        val codeValue = envelope["errorCode"] as? JsonPrimitive
        val code = codeValue?.takeUnless { it.isString }?.intOrNull
            ?: return WanResult.Failure(WanResult.Kind.DECODING, "服务数据格式异常")
        if (code == -1001) return WanResult.Failure(WanResult.Kind.SESSION, "登录已过期，请重新登录", businessCode = code)
        if (code != 0) return WanResult.Failure(WanResult.Kind.BUSINESS, "操作未成功，请检查内容后重试", businessCode = code)
        val data = envelope["data"] ?: JsonNull
        if (data == JsonNull && !nullable) return WanResult.Failure(WanResult.Kind.DECODING, "服务缺少必填数据")
        return WanResult.Success(data)
    }
}

/** 仅接受声明类型；缺省数字、可选空值和路径参数按附录逐项处理。 */
internal fun compileRequest(endpoint: WanEndpoint, params: Params): WanRequest {
    require(params.keys.all { key -> endpoint.arguments.any { it.key == key } })
    var path = endpoint.path
    val values = linkedMapOf<String, String>()
    for (argument in endpoint.arguments) {
        val value = params[argument.key] ?: argument.default
        if (value == null) {
            require(argument.optional)
            continue
        }
        require(if (argument.numeric) value is Int else value is String)
        val token = "{${argument.key}}"
        if (path.contains(token)) path = path.replace(token, value.toString())
        else values[argument.key] = value.toString()
    }
    return WanRequest(path, endpoint.method,
        query = if (endpoint.method == HttpMethod.Get) values else emptyMap(),
        form = if (endpoint.method == HttpMethod.Post) values else emptyMap())
}
