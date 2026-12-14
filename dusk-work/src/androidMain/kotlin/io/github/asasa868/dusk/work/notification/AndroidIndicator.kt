/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 检查通知授权，将任务服务类型交给系统前台调度器。
 */
package io.github.asasa868.dusk.work.notification

import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import io.github.asasa868.dusk.notification.channel.*
import io.github.asasa868.dusk.core.Outcome

internal actual fun indicator(host: Any?, type: DuskForegroundServiceType): Indicator = object : Indicator {
    private val context get() = if (host is CoroutineWorker) host.applicationContext else host as Context
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private fun number(id: String) = id.hashCode().takeIf { it != 0 } ?: 1
    override suspend fun show(id: String, percent: Int?) {
        if (!manager.areNotificationsEnabled()) throw NotificationDenied()
        if (Build.VERSION.SDK_INT >= 26) {
            val channels = notificationChannels(context)
            check(channels.ensureDefaults()["download"] is Outcome.Value)
            if (channels.find("download")?.importance == 0) throw NotificationDenied()
        }
        val notification = NotificationCompat.Builder(context, "download").setOngoing(true)
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("任务进度")
            .setOnlyAlertOnce(true).setProgress(100, percent ?: 0, percent == null).build()
        val service = if (Build.VERSION.SDK_INT < 29) 0 else when (type) {
            DuskForegroundServiceType.DATA_SYNC -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            DuskForegroundServiceType.MEDIA_PLAYBACK -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        }
        if (host is CoroutineWorker) host.setForeground(ForegroundInfo(number(id), notification, service))
        else manager.notify(number(id), notification)
    }
    override fun cancel(id: String) { manager.cancel(number(id)) }
}
