/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 平台通知权限模式与宿主挂接的 expect 契约。
 */
package io.github.asasa868.dusk.push.platform

/** 平台通知权限的当前状态；较早安卓版本借此区分无需申请与通知被禁。 */
public enum class NotificationPermissionMode {
    NOT_REQUIRED,
    REQUIRED,
    DISABLED,
    UNAVAILABLE,
}

/** 转交平台宿主对象，仅在对应平台需要使用。 */
internal expect fun attachPlatformPushHost(host: Any?)

/** 读取当前平台的通知权限模式，必要时由平台实际状态判定。 */
internal expect suspend fun platformNotificationPermissionMode(): NotificationPermissionMode

/** 平台通知能力不可用时的稳定原因码。 */
internal expect fun platformNotificationUnavailableReason(): String
