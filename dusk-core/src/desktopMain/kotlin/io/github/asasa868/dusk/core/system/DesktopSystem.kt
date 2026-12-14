package io.github.asasa868.dusk.core.system

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.plugin.*
import java.awt.*
import java.awt.event.*
import java.io.File
import java.net.NetworkInterface
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** 最后一个已登记窗口关闭时释放宿主和监听。 */
public class DesktopHost(private val scope: CoroutineScope, role: ProcessRole = ProcessRole.MAIN) : AppEvents {
    public val host: DuskHost = DuskHost(role)
    private val windows = mutableSetOf<Window>()
    private val active = MutableStateFlow(false)
    override val foreground: StateFlow<Boolean> = active.asStateFlow()
    override val memoryTrim: Flow<TrimEvent> = emptyFlow()
    private val listener = object : WindowAdapter() {
        override fun windowActivated(e: WindowEvent) { active.value = true }
        override fun windowDeactivated(e: WindowEvent) { active.value = windows.any { it.isActive } }
        override fun windowClosed(e: WindowEvent) {
            e.window.removeWindowListener(this)
            windows.remove(e.window)
            if (windows.isEmpty()) scope.launch(start = CoroutineStart.UNDISPATCHED) { close() }
        }
    }
    /** 在窗口线程登记，重复登记不增加订阅。 */
    public fun attach(window: Window) {
        check(SwingUtilities.isEventDispatchThread())
        if (windows.add(window)) window.addWindowListener(listener)
        active.value = windows.any { it.isActive }
    }
    override suspend fun close() {
        windows.forEach { it.removeWindowListener(listener) }
        windows.clear()
        active.value = false
        host.close()
    }
}

/** 定时检查非回环接口，无法可靠区分链路时保留未知。 */
public class DesktopNetworkMonitor(private val intervalMillis: Int = 3000) : NetworkMonitor {
    init { require(intervalMillis > 0) }
    private val online = MutableStateFlow<Boolean?>(null)
    private val link = MutableStateFlow(NetworkType.UNKNOWN)
    override val isConnected: StateFlow<Boolean?> = online.asStateFlow()
    override val type: StateFlow<NetworkType> = link.asStateFlow()
    private val timer = Timer(intervalMillis) { refresh() }
    private fun refresh() {
        online.value = runCatching { NetworkInterface.getNetworkInterfaces()?.toList()?.any { it.isUp && !it.isLoopback } }.getOrNull()
        link.value = if (online.value == false) NetworkType.NONE else NetworkType.UNKNOWN
    }
    override fun start() { if (!timer.isRunning) { refresh(); timer.start() } }
    override fun stop() { timer.stop(); online.value = null; link.value = NetworkType.UNKNOWN }
}

/** 文件授权只覆盖用户在系统面板选中的路径。 */
public class DesktopPermissionRequester(private val owner: Frame, private val selected: (File) -> Unit) : PermissionRequester() {
    override suspend fun request(key: Permission): PermissionStatus {
        val mode = when (key) {
            Permission.READ_FILE -> FileDialog.LOAD
            Permission.WRITE_FILE -> FileDialog.SAVE
            else -> return PermissionStatus.UNSUPPORTED
        }
        val dialog = FileDialog(owner, "选择文件", mode)
        try {
            dialog.isVisible = true
            val file = dialog.file ?: return PermissionStatus.DENIED
            selected(File(dialog.directory, file))
            return PermissionStatus.GRANTED
        } finally { dialog.dispose() }
    }
}

/** 只管理工厂返回的窗口，窗口关闭视为取消结果。 */
public class DesktopPageLauncher(
    private val create: (String, String, (String) -> Unit) -> Window?,
) : PageLauncher() {
    private val stack = mutableListOf<Window>()
    override suspend fun launch(id: String, payload: String): Outcome<String> {
        val result = CompletableDeferred<Outcome<String>>()
        val window = create(id, payload) { result.complete(Outcome.Value(it)) } ?: return Outcome.Unsupported(id, "page_missing")
        window.addWindowListener(object : WindowAdapter() {
            override fun windowClosed(e: WindowEvent) { result.complete(Outcome.Failure(DuskFailure("页面已关闭", "page_cancelled"))) }
        })
        stack += window
        return try { window.isVisible = true; result.await() } finally { stack.remove(window); window.dispose() }
    }
    override fun replace(id: String, payload: String): Boolean {
        val window = create(id, payload) {} ?: return false
        while (back()) Unit
        stack += window
        window.addWindowListener(object : WindowAdapter() {
            override fun windowClosed(e: WindowEvent) { stack.remove(window) }
        })
        window.isVisible = true
        return true
    }
    override fun back(): Boolean {
        val window = stack.removeLastOrNull() ?: return false
        window.dispose()
        return true
    }
}
