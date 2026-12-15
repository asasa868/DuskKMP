/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 进度以实际字节数为准，未知长度时使用不定进度。
 */
package io.github.asasa868.dusk.work.notification

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.work.runtime.WorkId
import io.github.asasa868.dusk.network.transfer.Progress
import kotlinx.coroutines.CancellationException

public enum class DuskForegroundServiceType { DATA_SYNC, MEDIA_PLAYBACK }
public interface ProgressNotifier {
    public suspend fun show(id: WorkId, progress: Progress): Outcome<Unit>
    public fun cancel(id: WorkId)
}
internal class NotificationDenied : Exception()internal interface Indicator {
    suspend fun show(id: String, percent: Int?)
    fun cancel(id: String)
}
internal expect fun indicator(host: Any?, type: DuskForegroundServiceType): Indicator
public class DuskWorkNotifications(host: Any? = null, type: DuskForegroundServiceType = DuskForegroundServiceType.DATA_SYNC) : ProgressNotifier {
    private val display = indicator(host, type)
    override suspend fun show(id: WorkId, progress: Progress): Outcome<Unit> = try {
        val total = progress.total
        require(id.isNotBlank() && progress.transferred >= 0 && (total == null || total >= progress.transferred))
        display.show(id, total?.takeIf { it > 0 }?.let { (100.0 * progress.transferred / it).toInt() })
        Outcome.Value(Unit)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Outcome.Failure(DuskFailure("进度通知不可用", if (e is NotificationDenied) "notification_denied" else "foreground_rejected"))
    }
    override fun cancel(id: WorkId): Unit = display.cancel(id)
}
