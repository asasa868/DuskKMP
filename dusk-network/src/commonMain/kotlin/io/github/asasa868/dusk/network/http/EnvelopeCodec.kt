/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:41"
 * @version 0.1.0-alpha01
 * @description 按显式字段和成功码解码，诊断不含响应正文。
 */
package io.github.asasa868.dusk.network.http

import io.github.asasa868.dusk.core.*
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.*

public sealed interface HttpResult<out T> {
    public data class Success<T>(val value: T) : HttpResult<T>
    public data class ApiFailure(val code: String, val message: String) : HttpResult<Nothing> {
        public val failure: DuskFailure = DuskFailure("业务拒绝", "api_failure", FailureCategory.BUSINESS)
    }
    public data class NetworkFailure(val failure: DuskFailure) : HttpResult<Nothing>
    public data class SerializationFailure(val failure: DuskFailure =
        DuskFailure("响应数据格式错误", "network_decoding", FailureCategory.DECODING)) : HttpResult<Nothing>
}

public data class EnvelopeFields(val code: String = "code", val message: String = "message", val data: String = "data") {
    init { require(setOf(code, message, data).size == 3 && listOf(code, message, data).none { it.isBlank() }) }
}

/** 允许空数据仍须调用方的解码器接受空值，缺失字段始终拒绝。 */
public class EnvelopeCodec(
    successCodes: Set<String>, private val fields: EnvelopeFields = EnvelopeFields(),
    private val allowNull: Boolean = false, private val format: Json = Json,
) {
    private val accepted = successCodes.toSet().also { require(it.isNotEmpty()) }

    public fun <T> decode(json: JsonElement, codec: DeserializationStrategy<T>): HttpResult<T> {
        val obj = json as? JsonObject ?: return HttpResult.SerializationFailure()
        val code = (obj[fields.code] as? JsonPrimitive)?.contentOrNull ?: return HttpResult.SerializationFailure()
        if (code !in accepted) return HttpResult.ApiFailure(code, (obj[fields.message] as? JsonPrimitive)?.contentOrNull.orEmpty())
        val data = obj[fields.data] ?: return HttpResult.SerializationFailure()
        if (data == JsonNull && !allowNull) return HttpResult.SerializationFailure()
        return try { HttpResult.Success(format.decodeFromJsonElement(codec, data)) }
        catch (_: IllegalArgumentException) { HttpResult.SerializationFailure() }
    }
}
