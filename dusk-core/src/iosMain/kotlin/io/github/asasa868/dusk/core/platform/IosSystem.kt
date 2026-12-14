@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package io.github.asasa868.dusk.core.system

import io.github.asasa868.dusk.core.*
import kotlin.coroutines.resume
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import platform.AVFoundation.*
import platform.Foundation.*
import platform.Network.*
import platform.UIKit.*
import platform.darwin.dispatch_get_main_queue

/** 调用方在主线程启停。停止后丢弃已经排队的回调。 */
public class IosNetworkMonitor : NetworkMonitor {
    private var monitor: nw_path_monitor_t? = null
    private val connected = MutableStateFlow<Boolean?>(null)
    private val link = MutableStateFlow(NetworkType.UNKNOWN)
    override val isConnected: StateFlow<Boolean?> = connected.asStateFlow()
    override val type: StateFlow<NetworkType> = link.asStateFlow()
    override fun start() {
        if (monitor != null) return
        val current = nw_path_monitor_create() ?: return
        monitor = current
        nw_path_monitor_set_queue(current, dispatch_get_main_queue())
        nw_path_monitor_set_update_handler(current) { path ->
            if (monitor === current && path != null) {
                val online = nw_path_get_status(path) == nw_path_status_satisfied
                connected.value = online
                link.value = when {
                    !online -> NetworkType.NONE
                    nw_path_uses_interface_type(path, nw_interface_type_wifi) -> NetworkType.WIFI
                    nw_path_uses_interface_type(path, nw_interface_type_cellular) -> NetworkType.CELLULAR
                    nw_path_uses_interface_type(path, nw_interface_type_wired) -> NetworkType.ETHERNET
                    else -> NetworkType.OTHER
                }
            }
        }
        nw_path_monitor_start(current)
    }
    override fun stop() {
        val current = monitor ?: return
        monitor = null
        nw_path_monitor_cancel(current)
        connected.value = null
        link.value = NetworkType.UNKNOWN
    }
}

/** 只有宿主声明用途后才触发系统授权。 */
public class IosPermissionRequester : PermissionRequester() {
    override suspend fun request(key: Permission): PermissionStatus {
        val (media, usage) = when (key) {
            Permission.CAMERA -> AVMediaTypeVideo to "NSCameraUsageDescription"
            Permission.MICROPHONE -> AVMediaTypeAudio to "NSMicrophoneUsageDescription"
            Permission.LOCAL_NETWORK -> return PermissionStatus.UNKNOWN
            else -> return PermissionStatus.UNSUPPORTED
        }
        val purpose = NSBundle.mainBundle.objectForInfoDictionaryKey(usage) as? String
        if (purpose.isNullOrBlank()) return PermissionStatus.UNSUPPORTED
        return when (AVCaptureDevice.authorizationStatusForMediaType(media)) {
            AVAuthorizationStatusAuthorized -> PermissionStatus.GRANTED
            AVAuthorizationStatusDenied -> PermissionStatus.PERMANENTLY_DENIED
            AVAuthorizationStatusRestricted -> PermissionStatus.DENIED
            else -> suspendCancellableCoroutine { continuation ->
                AVCaptureDevice.requestAccessForMediaType(media) { allowed ->
                    continuation.resume(if (allowed) PermissionStatus.GRANTED else PermissionStatus.DENIED)
                }
            }
        }
    }
    override fun openSettings(): Outcome<Unit> {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return super.openSettings()
        val app = UIApplication.sharedApplication
        if (!app.canOpenURL(url)) return super.openSettings()
        app.openURL(url, emptyMap<Any?, Any>(), null)
        return Outcome.Value(Unit)
    }
}

/** 使用宿主专属导航控制器。页面完成时调用回调，交互返回时宿主调用 back。 */
public class IosPageLauncher(
    private val navigation: UINavigationController,
    private val create: (String, String, (String) -> Unit) -> UIViewController?,
) : PageLauncher() {
    private val pending = mutableMapOf<UIViewController, CompletableDeferred<Outcome<String>>>()
    override suspend fun launch(id: String, payload: String): Outcome<String> {
        val result = CompletableDeferred<Outcome<String>>()
        val page = create(id, payload) { result.complete(Outcome.Value(it)) }
            ?: return Outcome.Unsupported(id, "page_missing")
        pending[page] = result
        try {
            navigation.pushViewController(page, true)
            return result.await()
        } finally {
            pending.remove(page)
            if (navigation.topViewController === page) navigation.popViewControllerAnimated(true)
        }
    }
    override fun replace(id: String, payload: String): Boolean {
        val page = create(id, payload) {} ?: return false
        navigation.setViewControllers(listOf(page), animated = true)
        pending.values.toList().forEach { it.complete(Outcome.Failure(DuskFailure("页面已关闭", "page_cancelled"))) }
        return true
    }
    override fun back(): Boolean {
        val page = navigation.popViewControllerAnimated(true) ?: return false
        pending[page]?.complete(Outcome.Failure(DuskFailure("页面已关闭", "page_cancelled")))
        return true
    }
}
