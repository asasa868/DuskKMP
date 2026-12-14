/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 05:25"
 * @version 0.1.0-alpha01
 * @description 由宿主声明的服务接管当前媒体会话，关闭时释放控制权。
 */
package io.github.asasa868.dusk.media.session

import android.content.Intent
import androidx.media3.session.*
import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.media.config.app
import io.github.asasa868.dusk.media.player.*

private var current: MediaSession? = null
public class DuskMediaSessionService : MediaSessionService() {
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = current
    override fun onCreate() {
        super.onCreate()
        current?.let { addSession(it) } ?: stopSelf()
    }
}
internal actual fun connect(player: DuskPlayer): Outcome<() -> Unit> {
    if (current != null) return Outcome.Failure(DuskFailure("会话已占用", "busy"))
    val intent = Intent(app, DuskMediaSessionService::class.java)
    if (app.packageManager.resolveService(intent, 0) == null) return Outcome.Unsupported("media.session", "宿主未声明服务")
    val session = MediaSession.Builder(app, (player.backend as ExoDuskPlayerEngine).native).build()
    current = session
    return try {
        checkNotNull(app.startService(intent))
        Outcome.Value { current = null; session.release(); app.stopService(intent); Unit }
    } catch (_: Exception) {
        current = null
        session.release()
        Outcome.Failure(DuskFailure("服务启动失败", "session_start"))
    }
}
