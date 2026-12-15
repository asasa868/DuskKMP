package io.github.asasa868.dusk.core.system

import io.github.asasa868.dusk.core.*
import io.github.asasa868.dusk.core.plugin.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.js.JsAny
import kotlin.coroutines.resume

private fun roleCode(): Int = js("typeof document !== 'undefined' ? 1 : typeof WorkerGlobalScope !== 'undefined' && globalThis instanceof WorkerGlobalScope ? 2 : 0")
private fun feature(name: String): Boolean = js("typeof globalThis[name] !== 'undefined'")
private fun mediaAvailable(): Boolean = js("!!globalThis.navigator?.mediaDevices?.getUserMedia")
private fun visible(): Boolean = js("document.visibilityState === 'visible'")
private fun online(): Boolean = js("navigator.onLine")
private fun listen(event: String, callback: () -> Unit): JsAny = js("(() => { const target = event === 'visibilitychange' ? document : globalThis; target.addEventListener(event,callback); return () => target.removeEventListener(event,callback); })()")
private fun release(listener: JsAny): Unit = js("listener()")

/** 检查浏览器当前上下文的实际能力。 */
public actual fun platformCapabilities(): CapabilityProvider = CapabilityProvider { id, operation ->
    when (id) {
        "app" -> if (roleCode() == 1 && operation != "memoryTrim") substitute else unsupported
        "network" -> if (feature("navigator")) substitute else unsupported
        "page" -> if (feature("history")) substitute else unsupported
        "permission" -> when (operation) {
            "camera", "microphone" -> if (mediaAvailable()) permissionRequired else unsupported
            "notifications" -> if (feature("Notification")) permissionRequired else unsupported
            else -> unsupported
        }
        "file" -> if (feature("Blob")) permissionRequired else unsupported
        "logging" -> if (feature("indexedDB")) substitute else unsupported
        "crash" -> if (feature("addEventListener")) substitute else unsupported
        else -> unconfigured
    }
}

/** 根节点释放或文档卸载时解除订阅。 */
public class BrowserHost(scope: CoroutineScope) : AppEvents {
    public val host: DuskHost = DuskHost(when (roleCode()) {
        1 -> ProcessRole.MAIN
        2 -> ProcessRole.SECONDARY
        else -> ProcessRole.UNKNOWN
    })
    private val active = MutableStateFlow(roleCode() == 1 && visible())
    override val foreground: StateFlow<Boolean> = active.asStateFlow()
    override val memoryTrim: Flow<TrimEvent> = emptyFlow()
    private val listeners = mutableListOf<JsAny>()
    init {
        if (roleCode() == 1) {
            listeners += listen("visibilitychange") { active.value = visible() }
            listeners += listen("pagehide") { scope.launch(start = CoroutineStart.UNDISPATCHED) { close() } }
        }
    }
    override suspend fun close() {
        listeners.forEach(::release)
        listeners.clear()
        active.value = false
        host.close()
    }
}

/** 浏览器只能报告在线提示。 */
public class BrowserNetworkMonitor : NetworkMonitor {
    private val connected = MutableStateFlow<Boolean?>(null)
    private val link = MutableStateFlow(NetworkType.UNKNOWN)
    private val listeners = mutableListOf<JsAny>()
    override val isConnected: StateFlow<Boolean?> = connected.asStateFlow()
    override val type: StateFlow<NetworkType> = link.asStateFlow()
    private fun update() {
        connected.value = online()
        link.value = if (connected.value == false) NetworkType.NONE else NetworkType.UNKNOWN
    }
    override fun start() {
        if (listeners.isNotEmpty()) return
        listeners += listen("online", ::update)
        listeners += listen("offline", ::update)
        update()
    }
    override fun stop() { listeners.forEach(::release); listeners.clear(); connected.value = null; link.value = NetworkType.UNKNOWN }
}

private fun browserRequest(name: String, done: (Int) -> Unit): Unit = js("""
(async () => {
    try {
        if (name === 'notifications') {
            const response = await Notification.requestPermission();
            done(response === 'granted' ? 1 : response === 'denied' ? 2 : 0);
        } else {
            const stream = await navigator.mediaDevices.getUserMedia({ video: name === 'camera', audio: name === 'microphone' });
            stream.getTracks().forEach(track => track.stop());
            done(1);
        }
    } catch (error) { done(error.name === 'NotAllowedError' ? 2 : 0); }
})()
""")
/** 在用户手势内调用，浏览器拒绝不推断永久性。 */
public class BrowserPermissionRequester : PermissionRequester() {
    override suspend fun request(key: Permission): PermissionStatus {
        val name = key.name.lowercase()
        if (platformCapabilities().status("permission", name) == unsupported) return PermissionStatus.UNSUPPORTED
        return suspendCancellableCoroutine { continuation ->
            browserRequest(name) { code -> continuation.resume(when (code) {
                1 -> PermissionStatus.GRANTED
                2 -> PermissionStatus.DENIED
                else -> PermissionStatus.UNKNOWN
            }) }
        }
    }
}

private fun setEntry(entry: String, replace: Boolean): Unit = js("history[replace ? 'replaceState' : 'pushState']({dusk:entry}, '', location.href)")
private fun currentEntry(): String? = js("history.state?.dusk ?? null")
private fun previous(): Unit = js("history.back()")

/** 仅在当前同源历史条目属于本宿主时回退。 */
public class BrowserPageLauncher(private val owner: String, private val render: (String, String) -> Unit) : PageLauncher(), DuskResource {
    private class Entry(val token: String, val id: String, val payload: String, val result: CompletableDeferred<Outcome<String>>)
    private val stack = mutableListOf<Entry>()
    private var sequence = 0L
    private val listener = listen("popstate") {
        val token = currentEntry()
        while (stack.isNotEmpty() && stack.last().token != token) dismiss()
        stack.lastOrNull()?.let { render(it.id, it.payload) }
    }
    private fun dismiss() { stack.removeLast().result.complete(Outcome.Failure(DuskFailure("页面返回", "page_cancelled"))) }
    private fun push(id: String, payload: String, replace: Boolean): Entry {
        val entry = Entry(owner + "." + ++sequence, id, payload, CompletableDeferred())
        setEntry(entry.token, replace)
        stack += entry
        render(id, payload)
        return entry
    }
    override suspend fun launch(id: String, payload: String): Outcome<String> {
        val entry = push(id, payload, false)
        try { return entry.result.await() } finally { if (!entry.result.isCompleted && stack.lastOrNull() === entry) back() }
    }
    /** 把结果交付给对应的等待方。 */
    public fun finish(value: String): Boolean {
        val entry = stack.lastOrNull() ?: return false
        if (currentEntry() != entry.token) return false
        entry.result.complete(Outcome.Value(value))
        return back()
    }
    override fun replace(id: String, payload: String): Boolean {
        val owned = stack.isNotEmpty() && currentEntry() == stack.last().token
        while (stack.isNotEmpty()) dismiss()
        push(id, payload, owned)
        return true
    }
    override fun back(): Boolean {
        if (stack.isEmpty() || currentEntry() != stack.last().token) return false
        dismiss()
        previous()
        return true
    }
    override suspend fun close() { release(listener); while (stack.isNotEmpty()) dismiss() }
}
