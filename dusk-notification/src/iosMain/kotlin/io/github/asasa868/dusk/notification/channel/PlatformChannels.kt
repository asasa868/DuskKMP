/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 该平台不提供安卓系统通知渠道，操作返回缺失原因。
 */
package io.github.asasa868.dusk.notification.channel

public actual fun notificationChannels(host: Any?): DuskNotificationChannels = DuskNotificationChannels()
