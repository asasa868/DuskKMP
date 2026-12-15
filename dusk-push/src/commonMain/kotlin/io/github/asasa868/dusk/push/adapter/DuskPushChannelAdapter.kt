/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 推送通道适配器契约，统一令牌、消息、点击与注册生命周期。
 */
package io.github.asasa868.dusk.push.adapter

import io.github.asasa868.dusk.push.event.DuskPushMessage
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** 各平台推送通道实现的统一接口；注销后令牌与事件流应由实现清空。 */
public interface DuskPushChannelAdapter {
    /** 稳定通道标识，同一客户端内不可重复绑定。 */
    public val id: String

    /** 当前通道令牌；未就绪或注销后为 null。 */
    public val token: StateFlow<String?>

    /** 通道收到的推送消息流。 */
    public val messages: SharedFlow<DuskPushMessage>

    /** 通道收到的点击事件流。 */
    public val clicks: SharedFlow<DuskPushMessage>

    /** 向平台注册通道并申请令牌；失败时抛出异常由客户端标记失败。 */
    public suspend fun register()

    /** 注销通道并释放平台资源。 */
    public suspend fun unregister()
}
