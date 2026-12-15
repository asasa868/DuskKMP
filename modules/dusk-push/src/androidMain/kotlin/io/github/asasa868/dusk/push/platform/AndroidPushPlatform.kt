/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description Android 平台通知权限判定、宿主通知入口与本地通道适配器。
 */
package io.github.asasa868.dusk.push.platform

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.push.DuskPush
import io.github.asasa868.dusk.push.adapter.DuskPushChannelAdapter
import io.github.asasa868.dusk.push.event.DuskPushMessage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

private var pushHostContext: Context? = null

/** 根据 API 与系统通知开关判定权限模式；33 起统一走运行时权限。 */
internal fun androidPermissionMode(api: Int, notificationsEnabled: Boolean): NotificationPermissionMode =
    if (api >= 33) NotificationPermissionMode.REQUIRED
    else if (notificationsEnabled) NotificationPermissionMode.NOT_REQUIRED
    else NotificationPermissionMode.DISABLED

internal actual fun attachPlatformPushHost(host: Any?) {
    if (host is Context) {
        pushHostContext = host.applicationContext ?: host
    }
}

internal actual suspend fun platformNotificationPermissionMode(): NotificationPermissionMode {
    val api = Build.VERSION.SDK_INT
    if (api >= 33) return NotificationPermissionMode.REQUIRED
    val context = pushHostContext
    val enabled = if (context == null) {
        true
    } else {
        try {
            context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: true
        } catch (_: Throwable) {
            true
        }
    }
    return androidPermissionMode(api, enabled)
}

internal actual fun platformNotificationUnavailableReason(): String = "android_notification_unavailable"

/** Android 宿主通知入口，负责点击意图转交、渠道创建与真实通知发送。 */
public class AndroidPushHost(private val context: Context) {
    init {
        attachPlatformPushHost(context)
    }

    /** 从启动意图提取点击地址并交给共享客户端分发。 */
    public fun handleClickIntent(intent: Intent?): Boolean {
        val uri = intent?.data?.toString() ?: return false
        return DuskPush.client().handleClickUri(uri)
    }

    /** 在 API 26 及以上创建通知渠道，低版本直接视为成功。 */
    public fun ensureChannel(id: String = "dusk_push", name: String = "推送消息"): Outcome<Unit> = try {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = context.getSystemService(NotificationManager::class.java)
                ?: return Outcome.Failure(DuskFailure("通知服务不可用", "notification_unavailable"))
            val channel = NotificationChannel(id, name, NotificationManager.IMPORTANCE_DEFAULT)
            manager.createNotificationChannel(channel)
        }
        Outcome.Value(Unit)
    } catch (_: Throwable) {
        Outcome.Failure(DuskFailure("通知渠道创建失败", "notification_channel_failed"))
    }

    /** 发送真实系统通知，点击时通过显式目标 Activity 打开 clickUri。 */
    @Suppress("DEPRECATION")
    public fun showNotification(
        message: DuskPushMessage,
        target: Class<out Activity>,
        requestCode: Int = 0,
    ): Outcome<Unit> {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return Outcome.Failure(DuskFailure("通知不可用", "notification_unavailable"))
        }
        return try {
            val manager = context.getSystemService(NotificationManager::class.java)
                ?: return Outcome.Failure(DuskFailure("通知服务不可用", "notification_unavailable"))
            if (!manager.areNotificationsEnabled()) {
                return Outcome.Failure(DuskFailure("通知不可用", "notification_unavailable"))
            }
            val channelId = message.channelId.ifBlank { "dusk_push" }
            if (Build.VERSION.SDK_INT >= 26) {
                when (val channel = ensureChannel(channelId)) {
                    is Outcome.Failure -> return channel
                    is Outcome.Unsupported -> return channel
                    is Outcome.Value -> Unit
                }
            }
            val clickUri = message.clickUri
            val launchIntent = if (clickUri.isNullOrBlank()) {
                Intent(context, target)
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(clickUri)).setClass(context, target)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val builder = if (Build.VERSION.SDK_INT >= 26) {
                Notification.Builder(context, channelId)
            } else {
                Notification.Builder(context)
            }
            val notification = builder
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(message.title ?: "DuskPush")
                .setContentText(message.body ?: "")
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()
            manager.notify(requestCode, notification)
            Outcome.Value(Unit)
        } catch (_: Throwable) {
            Outcome.Failure(DuskFailure("通知发送失败", "notification_send_failed"))
        }
    }
}

/**
 * Android 本地通道占位实现。
 * 真实厂商 SDK（如系统级推送服务）由宿主接入并通过回调驱动消息与点击 Flow；
 * 此处只提供可直接使用的本地通知通道与令牌占位，不伪造厂商服务端送达。
 */
public class AndroidVendorPushAdapter(
    private val context: Context,
    override val id: String = "vendor",
    private val target: Class<out Activity>,
) : DuskPushChannelAdapter {
    private val tokenState = MutableStateFlow<String?>(null)
    private val messageFlow = MutableSharedFlow<DuskPushMessage>(extraBufferCapacity = 32)
    private val clickFlow = MutableSharedFlow<DuskPushMessage>(extraBufferCapacity = 32)

    override val token: StateFlow<String?> = tokenState.asStateFlow()
    override val messages: SharedFlow<DuskPushMessage> = messageFlow.asSharedFlow()
    override val clicks: SharedFlow<DuskPushMessage> = clickFlow.asSharedFlow()

    override suspend fun register() {
        tokenState.value = "android-local-" + id
    }

    override suspend fun unregister() {
        tokenState.value = null
    }

    /** 通过本地通知展示消息并同步推送到消息流，供宿主统一走客户端分发。 */
    public suspend fun deliver(message: DuskPushMessage): Outcome<Unit> {
        val normalized = if (message.channelId.isBlank()) message.copy(channelId = id) else message
        val result = AndroidPushHost(context).showNotification(normalized, target)
        if (result is Outcome.Value) messageFlow.emit(normalized)
        return result
    }

    /** 将宿主收到的点击事件送入点击流。 */
    public suspend fun deliverClick(message: DuskPushMessage) {
        val normalized = if (message.channelId.isBlank()) message.copy(channelId = id) else message
        clickFlow.emit(normalized)
    }
}
