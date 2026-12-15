/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 桌面平台托盘通知与常驻 HTTP 推送连接。
 */
package io.github.asasa868.dusk.push.platform

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.push.adapter.DuskPushChannelAdapter
import io.github.asasa868.dusk.push.event.DuskPushMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.awt.Color
import java.awt.GraphicsEnvironment
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import java.net.HttpURLConnection
import java.net.URL
import java.io.IOException

internal actual fun attachPlatformPushHost(host: Any?) {}

internal actual suspend fun platformNotificationPermissionMode(): NotificationPermissionMode =
    if (DesktopPushHost().trayAvailable()) {
        NotificationPermissionMode.NOT_REQUIRED
    } else {
        NotificationPermissionMode.UNAVAILABLE
    }

internal actual fun platformNotificationUnavailableReason(): String = "tray_unavailable"

/** 桌面托盘通知宿主，托盘不可用时返回明确的不支持结果。 */
public class DesktopPushHost(
    private val availability: Boolean? = null,
) {
    /** 当前系统托盘是否可用且非无头环境。 */
    public fun trayAvailable(): Boolean = availability ?: detectTray()

    /** 通过真实系统托盘图标展示通知，点击时回调 clickUri。 */
    public fun showNotification(message: DuskPushMessage, onClick: (String?) -> Unit): Outcome<Unit> {
        if (!trayAvailable()) {
            return Outcome.Unsupported("push.notification", "tray_unavailable")
        }
        return try {
            val tray = SystemTray.getSystemTray()
            val icon = TrayIcon(createTrayImage(), message.title ?: "DuskPush")
            icon.addActionListener { onClick(message.clickUri) }
            tray.add(icon)
            icon.displayMessage(message.title ?: "DuskPush", message.body.orEmpty(), TrayIcon.MessageType.INFO)
            Outcome.Value(Unit)
        } catch (_: Throwable) {
            Outcome.Failure(DuskFailure("桌面通知发送失败", "desktop_notification_failed"))
        }
    }

    private fun detectTray(): Boolean = try {
        !GraphicsEnvironment.isHeadless() && SystemTray.isSupported()
    } catch (_: Throwable) {
        false
    }

    private fun createTrayImage(): BufferedImage = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB).also { image ->
        val graphics = image.createGraphics()
        try {
            graphics.color = Color(0x33, 0x99, 0xFF)
            graphics.fillRoundRect(0, 0, 16, 16, 4, 4)
        } finally {
            graphics.dispose()
        }
    }
}

@Serializable
private data class DesktopPushPayload(
    val title: String? = null,
    val body: String? = null,
    val data: Map<String, String> = emptyMap(),
    val clickUri: String? = null,
)

private val desktopPushJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

/** 把常驻连接返回的单行 JSON 解析为推送消息，非法行返回 null。 */
internal fun parseDesktopPushLine(channelId: String, line: String): DuskPushMessage? {
    val trimmed = line.trim()
    if (trimmed.isEmpty()) return null
    return try {
        val payload = desktopPushJson.decodeFromString(DesktopPushPayload.serializer(), trimmed)
        DuskPushMessage(
            channelId = channelId,
            title = payload.title,
            body = payload.body,
            data = payload.data,
            clickUri = payload.clickUri,
        )
    } catch (_: Exception) {
        null
    }
}

/**
 * 桌面宿主常驻推送连接，定时以 HTTP GET 读取多行 JSON 并转为消息与点击事件。
 * 连接中断后等待两秒重连，注销时取消循环并断开当前连接。
 */
public class DesktopPushConnection(
    override val id: String,
    private val url: String,
    private val scope: CoroutineScope,
) : DuskPushChannelAdapter {
    private val tokenState = MutableStateFlow<String?>(null)
    private val messageFlow = MutableSharedFlow<DuskPushMessage>(extraBufferCapacity = 64)
    private val clickFlow = MutableSharedFlow<DuskPushMessage>(extraBufferCapacity = 64)

    override val token: StateFlow<String?> = tokenState.asStateFlow()
    override val messages: SharedFlow<DuskPushMessage> = messageFlow.asSharedFlow()
    override val clicks: SharedFlow<DuskPushMessage> = clickFlow.asSharedFlow()

    private var job: Job? = null

    @Volatile
    private var connection: HttpURLConnection? = null

    override suspend fun register() {
        if (job?.isActive == true) return
        tokenState.value = url
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                try {
                    val current = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5_000
                        readTimeout = 30_000
                        requestMethod = "GET"
                    }
                    connection = current
                    current.inputStream.bufferedReader().use { reader ->
                        while (isActive) {
                            val line = reader.readLine() ?: break
                            val message = parseDesktopPushLine(id, line) ?: continue
                            messageFlow.emit(message)
                            if (!message.clickUri.isNullOrBlank()) clickFlow.emit(message)
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: IOException) {
                    // 连接中断属于常态，等待后重连。
                } catch (_: Throwable) {
                    // 单次读取异常不终止常驻循环。
                } finally {
                    connection?.disconnect()
                    connection = null
                }
                if (isActive) delay(2_000)
            }
        }
    }

    override suspend fun unregister() {
        job?.cancel()
        connection?.disconnect()
        connection = null
        job?.join()
        job = null
        tokenState.value = null
    }
}
