/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 06:23"
 * @version 0.1.0-alpha01
 * @description 任务窗与可选托盘共同显示进度并在取消时释放。
 */
package io.github.asasa868.dusk.work.notification

import java.awt.*
import java.awt.image.BufferedImage
import javax.swing.*

private class TaskWindow {
    val bar = JProgressBar(0, 100)
    val frame = JFrame("任务进度").apply { add(bar); pack(); isVisible = true }
    val icon = if (SystemTray.isSupported()) {
        val image = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply { color = Color.BLUE; fillOval(1, 1, 14, 14); dispose() }
        TrayIcon(image).also { SystemTray.getSystemTray().add(it) }
    } else null
    fun close() { frame.dispose(); icon?.let { SystemTray.getSystemTray().remove(it) } }
}
private fun ui(action: () -> Unit) { if (EventQueue.isDispatchThread()) action() else EventQueue.invokeAndWait(action) }
internal actual fun indicator(host: Any?, type: DuskForegroundServiceType): Indicator = object : Indicator {
    private val windows = mutableMapOf<String, TaskWindow>()
    override suspend fun show(id: String, percent: Int?) = ui {
        val window = windows.getOrPut(id) { TaskWindow() }
        window.bar.isIndeterminate = percent == null
        window.bar.value = percent ?: 0
        window.icon?.toolTip = percent?.let { "$it%" } ?: "运行中"
    }
    override fun cancel(id: String) = ui { windows.remove(id)?.close() }
}
