/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 00:28"
 * @version 0.1.0-alpha01
 * @description 以栈项为边界等待并原子消费回传结果。
 */
package io.github.asasa868.dusk.navigation.guard

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** 只保存显式序列化的页面回传值。 */
@Serializable
public data class RouteResult(public val payload: JsonElement)

/** 结果键是接收者栈项的唯一标识。 */
public interface DuskNavResultStore {
    /** 回到接收者并交付结果，拒绝未知接收者和未消费的重复值。 */
    public fun finish(key: String, result: RouteResult)
    /** 等待并取走一个结果，接收者离栈时取消等待。 */
    public suspend fun results(key: String): RouteResult
}
