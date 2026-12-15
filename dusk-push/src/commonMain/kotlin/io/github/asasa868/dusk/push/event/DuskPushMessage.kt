/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 跨平台推送消息模型，承载展示内容、附加数据与点击地址。
 */
package io.github.asasa868.dusk.push.event

import kotlinx.serialization.Serializable

/** 单个推送通道收到的消息；点击地址为空表示不触发路由。 */
@Serializable
public data class DuskPushMessage(
    public val channelId: String,
    public val title: String? = null,
    public val body: String? = null,
    public val data: Map<String, String> = emptyMap(),
    public val clickUri: String? = null,
)
