/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 推送延迟插件配置，冻结后保持不变。
 */
package io.github.asasa868.dusk.push.plugin

/** 推送插件配置；router 返回是否消费点击地址，host 转交平台宿主对象。 */
public data class PushConfig(
    public val enabled: Boolean = true,
    public val autoRouteClicks: Boolean = true,
    public val router: (String) -> Boolean = { false },
    public val host: Any? = null,
)
