/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 渠道已有配置归用户所有，默认集先建组。
 */
package io.github.asasa868.dusk.notification.channel

import io.github.asasa868.dusk.core.*

public data class ChannelSpec(val id: String, val name: String, val importance: Int, val group: String? = null) {
    init { require(id.isNotBlank() && name.isNotBlank() && importance in 1..5 && group?.isBlank() != true) }
}
public data class ChannelSnapshot(val id: String, val importance: Int, val group: String?)
public enum class ChannelOutcome { CREATED, EXISTING, IMPORTANCE_DIFFERS }
internal fun decision(spec: ChannelSpec, old: ChannelSnapshot?): ChannelOutcome = when {
    old == null -> ChannelOutcome.CREATED
    old.importance != spec.importance -> ChannelOutcome.IMPORTANCE_DIFFERS
    else -> ChannelOutcome.EXISTING
}
internal interface Channels {
    fun find(id: String): ChannelSnapshot?
    fun create(spec: ChannelSpec)
    fun group(id: String, name: String)
    fun delete(id: String, group: Boolean)
}
public class DuskNotificationChannels internal constructor(private val system: Channels? = null) {
    private fun <T> use(action: Channels.() -> T): Outcome<T> = try {
        if (system == null) Outcome.Unsupported("notification.channel", "当前系统没有通知渠道")
        else Outcome.Value(system.action())
    } catch (_: Exception) { Outcome.Failure(DuskFailure("通知渠道操作失败", "channel_failed")) }
    public fun find(id: String): ChannelSnapshot? = system?.find(id)
    public fun createGroup(id: String, name: String): Outcome<Unit> = use {
        require(id.isNotBlank() && name.isNotBlank())
        group(id, name)
    }
    public fun deleteGroup(id: String): Outcome<Unit> = use { delete(id, true) }
    public fun delete(id: String): Outcome<Unit> = use { delete(id, false) }
    public fun ensure(spec: ChannelSpec): Outcome<ChannelOutcome> = use {
        val result = decision(spec, find(spec.id))
        if (result == ChannelOutcome.CREATED) {
            create(spec)
            checkNotNull(find(spec.id))
        }
        result
    }
    public fun ensureDefaults(): Map<String, Outcome<ChannelOutcome>> {
        val group = createGroup("dusk", "应用通知")
        return listOf(ChannelSpec("call", "电话", 4, "dusk"), ChannelSpec("message", "消息", 3, "dusk"),
            ChannelSpec("media", "媒体", 2, "dusk"), ChannelSpec("download", "下载", 2, "dusk")).associate {
            it.id to when (group) {
                is Outcome.Value -> ensure(it)
                is Outcome.Unsupported -> group
                is Outcome.Failure -> group
            }
        }
    }
}
public expect fun notificationChannels(host: Any? = null): DuskNotificationChannels
