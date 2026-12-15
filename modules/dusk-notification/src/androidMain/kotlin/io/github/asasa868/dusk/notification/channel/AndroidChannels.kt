/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 仅在支持渠道的系统接入通知管理器。
 */
package io.github.asasa868.dusk.notification.channel

import android.app.*
import android.content.Context
import android.os.Build

internal fun hasChannels(api: Int): Boolean = api >= 26
public actual fun notificationChannels(host: Any?): DuskNotificationChannels {
    if (host !is Context || !hasChannels(Build.VERSION.SDK_INT)) return DuskNotificationChannels()
    val manager = host.getSystemService(NotificationManager::class.java)
    return DuskNotificationChannels(object : Channels {
        override fun find(id: String) = manager.getNotificationChannel(id)?.let { ChannelSnapshot(it.id, it.importance, it.group) }
        override fun create(spec: ChannelSpec) {
            manager.createNotificationChannel(NotificationChannel(spec.id, spec.name, spec.importance).apply { group = spec.group })
        }
        override fun group(id: String, name: String) = manager.createNotificationChannelGroup(NotificationChannelGroup(id, name))
        override fun delete(id: String, group: Boolean) {
            if (group) manager.deleteNotificationChannelGroup(id) else manager.deleteNotificationChannel(id)
        }
    })
}
