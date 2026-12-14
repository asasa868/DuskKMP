package io.github.asasa868.dusk.core.system

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.net.*
import android.os.Bundle
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.*

/** 记录本应用可见活动和系统内存提示，活动引用不延长页面寿命。 */
public class AndroidAppEvents(
    private val app: Application, private val managed: (Activity) -> Boolean = { false },
) : AppEvents, Application.ActivityLifecycleCallbacks, ComponentCallbacks2 {
    private val active = MutableStateFlow(false)
    private val trim = MutableSharedFlow<TrimEvent>(extraBufferCapacity = 8)
    private val stack = mutableListOf<WeakReference<Activity>>()
    private var visible = 0
    override val foreground: StateFlow<Boolean> = active.asStateFlow()
    override val memoryTrim: Flow<TrimEvent> = trim.asSharedFlow()
    init { app.registerActivityLifecycleCallbacks(this); app.registerComponentCallbacks(this) }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (managed(activity)) stack += WeakReference(activity)
    }
    override fun onActivityDestroyed(activity: Activity) { stack.removeAll { it.get() == null || it.get() === activity } }
    override fun onActivityStarted(activity: Activity) { visible++; active.value = true }
    override fun onActivityStopped(activity: Activity) { visible = (visible - 1).coerceAtLeast(0); active.value = visible > 0 }
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onConfigurationChanged(newConfig: Configuration) {}
    override fun onLowMemory() { trim.tryEmit(TrimEvent(80)) }
    override fun onTrimMemory(level: Int) { trim.tryEmit(TrimEvent(level)) }
    internal fun finish(all: Boolean): Boolean {
        val current = stack.mapNotNull { it.get() }.filterNot { it.isFinishing || it.isDestroyed }
        if (current.isEmpty()) return false
        (if (all) current.asReversed() else current.takeLast(1)).forEach { it.finish() }
        return true
    }
    override suspend fun close() {
        app.unregisterActivityLifecycleCallbacks(this)
        app.unregisterComponentCallbacks(this)
        active.value = false
        stack.clear()
    }
}

/** 监听默认网络，停止后忽略旧回调。宿主须声明网络状态权限。 */
public class AndroidNetworkMonitor(context: Context) : NetworkMonitor {
    private val manager = checkNotNull(context.getSystemService(ConnectivityManager::class.java))
    private val online = MutableStateFlow<Boolean?>(null)
    private val link = MutableStateFlow(NetworkType.UNKNOWN)
    private var callback: ConnectivityManager.NetworkCallback? = null
    override val isConnected: StateFlow<Boolean?> = online.asStateFlow()
    override val type: StateFlow<NetworkType> = link.asStateFlow()
    @Synchronized private fun update(source: ConnectivityManager.NetworkCallback, caps: NetworkCapabilities?) {
        if (callback !== source) return
        online.value = caps != null
        link.value = when {
            caps == null -> NetworkType.NONE
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkType.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkType.CELLULAR
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkType.ETHERNET
            else -> NetworkType.OTHER
        }
    }
    @Synchronized override fun start() {
        if (callback != null) return
        val listener = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { update(this, caps) }
            override fun onLost(network: Network) { update(this, null) }
        }
        val initial = manager.getNetworkCapabilities(manager.activeNetwork)
        manager.registerDefaultNetworkCallback(listener)
        callback = listener
        update(listener, initial)
    }
    @Synchronized override fun stop() {
        val listener = callback ?: return
        callback = null
        manager.unregisterNetworkCallback(listener)
        online.value = null
        link.value = NetworkType.UNKNOWN
    }
}
