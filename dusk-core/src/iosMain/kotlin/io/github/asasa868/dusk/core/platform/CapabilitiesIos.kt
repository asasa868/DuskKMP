@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.core.system

import io.github.asasa868.dusk.core.plugin.*
import kotlinx.coroutines.flow.*
import platform.Foundation.*
import platform.UIKit.*

/** 原生应用按当前系统与宿主配置实时判断。 */
public actual fun platformCapabilities(): CapabilityProvider = CapabilityProvider { id, operation ->
    when (id) {
        "app" -> if (NSBundle.mainBundle.bundlePath.endsWith(".appex")) unsupported else native
        "network" -> native
        "page" -> if (NSBundle.mainBundle.bundlePath.endsWith(".appex")) unsupported else native
        "file" -> permissionRequired
        "logging" -> if (NSFileManager.defaultManager.isWritableFileAtPath(NSHomeDirectory())) native else permissionRequired
        "crash" -> substitute
        "permission" -> if (operation == "settings" && UIApplication.sharedApplication.canOpenURL(
                checkNotNull(NSURL.URLWithString(UIApplicationOpenSettingsURLString)))) native else permissionRequired
        else -> unconfigured
    }
}

/** 监听系统通知，关闭时卸载与当前宿主对应的观察者。 */
public class IosHost : AppEvents {
    public val host: DuskHost = DuskHost(if (NSBundle.mainBundle.bundlePath.endsWith(".appex")) ProcessRole.SECONDARY else ProcessRole.MAIN)
    private val center = NSNotificationCenter.defaultCenter
    private val active = MutableStateFlow(UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive)
    private val trim = MutableSharedFlow<TrimEvent>(extraBufferCapacity = 4)
    override val foreground: StateFlow<Boolean> = active.asStateFlow()
    override val memoryTrim: Flow<TrimEvent> = trim.asSharedFlow()
    private val observers = listOf(
        center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) { active.value = true },
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { active.value = false },
        center.addObserverForName(UIApplicationDidReceiveMemoryWarningNotification, null, NSOperationQueue.mainQueue) { trim.tryEmit(TrimEvent(80)) },
    )
    override suspend fun close() {
        observers.forEach { center.removeObserver(it) }
        active.value = false
        host.close()
    }
}
