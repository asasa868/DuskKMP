/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description iOS 通知权限读取与本地通知宿主实现。
 */
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.push.platform

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.push.event.DuskPushMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.UserNotifications.*
import kotlin.coroutines.resume

internal actual fun attachPlatformPushHost(host: Any?) {}

internal actual suspend fun platformNotificationPermissionMode(): NotificationPermissionMode {
    val settings = try {
        suspendCancellableCoroutine<UNNotificationSettings> { continuation ->
            UNUserNotificationCenter.currentNotificationCenter()
                .getNotificationSettingsWithCompletionHandler { settings ->
                    if (continuation.isActive) continuation.resume(settings)
                }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        return NotificationPermissionMode.UNAVAILABLE
    }
    return when (settings.authorizationStatus) {
        UNAuthorizationStatusAuthorized,
        UNAuthorizationStatusProvisional,
        UNAuthorizationStatusEphemeral -> NotificationPermissionMode.NOT_REQUIRED
        UNAuthorizationStatusDenied -> NotificationPermissionMode.DISABLED
        else -> NotificationPermissionMode.REQUIRED
    }
}

internal actual fun platformNotificationUnavailableReason(): String = "ios_notification_unavailable"

/** iOS 通知宿主，请求系统授权并通过用户通知中心投递本地通知。 */
public class IosPushHost {
    /** 请求通知展示、角标与声音授权，拒绝时返回明确失败。 */
    public suspend fun requestAuthorization(): Outcome<Unit> =
        suspendCancellableCoroutine { continuation ->
            val center = UNUserNotificationCenter.currentNotificationCenter()
            center.requestAuthorizationWithOptions(
                UNAuthorizationOptionAlert or UNAuthorizationOptionBadge or UNAuthorizationOptionSound,
            ) { granted, error ->
                if (!continuation.isActive) return@requestAuthorizationWithOptions
                val outcome = when {
                    granted -> Outcome.Value(Unit)
                    error != null -> Outcome.Failure(DuskFailure("通知授权失败", "notification_permission_failed"))
                    else -> Outcome.Failure(DuskFailure("通知授权被拒绝", "notification_permission_denied"))
                }
                continuation.resume(outcome)
            }
        }

    /** 构造并提交本地通知请求，clickUri 写入 userInfo 供宿主点击分发。 */
    public suspend fun showNotification(message: DuskPushMessage): Outcome<Unit> =
        suspendCancellableCoroutine { continuation ->
            val content = UNMutableNotificationContent()
            content.setTitle(message.title ?: "DuskPush")
            content.setBody(message.body ?: "")
            val userInfo = mutableMapOf<Any?, Any>()
            message.data.forEach { (key, value) -> userInfo[key] = value }
            message.clickUri?.let { userInfo["clickUri"] = it }
            if (userInfo.isNotEmpty()) content.setUserInfo(userInfo)
            val identifier = "dusk-push-" + message.channelId + "-" + message.hashCode()
            val request = UNNotificationRequest.requestWithIdentifier(identifier, content, null)
            UNUserNotificationCenter.currentNotificationCenter()
                .addNotificationRequest(request) { error ->
                    if (!continuation.isActive) return@addNotificationRequest
                    val outcome = if (error == null) {
                        Outcome.Value(Unit)
                    } else {
                        Outcome.Failure(DuskFailure("iOS 本地通知失败", "ios_notification_failed"))
                    }
                    continuation.resume(outcome)
                }
        }
}
