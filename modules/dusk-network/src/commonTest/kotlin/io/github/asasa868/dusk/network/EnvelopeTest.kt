/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/14 19:42"
 * @version 0.1.0-alpha01
 * @description 验证成功码副本和空值边界。
 */
package io.github.asasa868.dusk.network

import io.github.asasa868.dusk.network.http.*
import kotlinx.serialization.builtins.*
import kotlinx.serialization.json.*
import kotlin.test.*

class EnvelopeTest {
    @Test fun frozenCodesAndExplicitNulls() {
        val codes = mutableSetOf("0")
        val decoder = EnvelopeCodec(codes)
        codes.clear()
        val codec = String.serializer().nullable
        fun data(code: Int, value: String?) = buildJsonObject { put("code", code); put("data", value) }
        assertEquals(HttpResult.Success("ok"), decoder.decode(data(0, "ok"), codec))
        assertIs<HttpResult.ApiFailure>(decoder.decode(data(1, "bad"), codec))
        assertIs<HttpResult.SerializationFailure>(decoder.decode(data(0, null), codec))
        assertEquals(HttpResult.Success(null), EnvelopeCodec(setOf("0"), allowNull = true).decode(data(0, null), codec))
    }
}
