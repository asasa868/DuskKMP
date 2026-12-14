/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 在宿主视图中展示任务进度。
 */
package io.github.asasa868.dusk.work.notification

import kotlinx.coroutines.*
import platform.UIKit.*
import platform.darwin.*

internal actual fun indicator(host: Any?, type: DuskForegroundServiceType): Indicator = object : Indicator {
    private val bars = mutableMapOf<String, UIProgressView>()
    override suspend fun show(id: String, percent: Int?) = withContext(Dispatchers.Main) {
        val owner = host as UIView
        val bar = bars.getOrPut(id) { UIProgressView().also { owner.addSubview(it) } }
        bar.setProgress((percent ?: 0) / 100f, true)
    }
    override fun cancel(id: String) { dispatch_async(dispatch_get_main_queue()) { bars.remove(id)?.removeFromSuperview() } }
}
