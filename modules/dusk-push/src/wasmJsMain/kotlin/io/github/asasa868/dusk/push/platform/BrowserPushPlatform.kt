/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 浏览器通知权限、服务工作线程订阅与页面消息桥接。
 */
package io.github.asasa868.dusk.push.platform

import io.github.asasa868.dusk.core.DuskFailure
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.push.adapter.DuskPushChannelAdapter
import io.github.asasa868.dusk.push.event.DuskPushMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlin.coroutines.resume
import kotlin.js.JsAny

private fun secureContextJs(): Boolean = js("typeof isSecureContext !== 'undefined' && isSecureContext")
private fun serviceWorkerExistsJs(): Boolean = js("typeof navigator !== 'undefined' && !!navigator.serviceWorker")
private fun notificationExistsJs(): Boolean = js("typeof Notification !== 'undefined'")
private fun notificationPermissionJs(): String =
    js("typeof Notification !== 'undefined' ? Notification.permission : 'unsupported'")

private fun registerServiceWorkerJs(done: (String) -> Unit): Unit = js("""
(async () => {
    try {
        if (typeof navigator === 'undefined' || !navigator.serviceWorker || !isSecureContext) {
            done('0|service_worker_unavailable');
            return;
        }
        const registration = await navigator.serviceWorker.register('/service-worker.js');
        const value = registration.scope || (registration.active && registration.active.scriptURL) || 'service-worker';
        done('1|' + value);
    } catch (error) {
        done('0|' + (error && error.message ? error.message : String(error)));
    }
})()
""")

/**
 * 订阅推送并上报后端；成功时返回 '1|endpoint'，失败返回 '0|原因'。
 * 服务工作线程向页面发送两类消息：
 * {duskPushMessage:{channelId,title,body,data,clickUri}} 与 {duskPushClick: uri}，
 * 页面通过 navigator.serviceWorker 的 message 监听转换为消息流与点击流。
 */
private fun subscribePushJs(
    workerUrl: String,
    applicationServerKey: String,
    backendUrl: String,
    channelId: String,
    done: (String) -> Unit,
): Unit = js("""
(async () => {
    try {
        if (typeof navigator === 'undefined' || !navigator.serviceWorker || !isSecureContext) {
            done('0|service_worker_unavailable');
            return;
        }
        const registration = await navigator.serviceWorker.register(workerUrl);
        if (!registration.pushManager) {
            done('0|push_api_unavailable');
            return;
        }
        const options = { userVisibleOnly: true };
        if (applicationServerKey) {
            const padding = '='.repeat((4 - applicationServerKey.length % 4) % 4);
            const base64 = (applicationServerKey + padding).replace(/-/g, '+').replace(/_/g, '/');
            const raw = atob(base64);
            const bytes = new Uint8Array(raw.length);
            for (let i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
            options.applicationServerKey = bytes;
        }
        const subscription = await registration.pushManager.subscribe(options);
        const json = subscription.toJSON ? subscription.toJSON() : {};
        const endpoint = json.endpoint || subscription.endpoint || '';
        const keys = json.keys || {};
        const response = await fetch(backendUrl, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ channelId: channelId, endpoint: endpoint, keys: keys })
        });
        if (!response.ok) {
            try { await subscription.unsubscribe(); } catch (_) {}
            done('0|backend_status_' + response.status);
            return;
        }
        done('1|' + endpoint);
    } catch (error) {
        done('0|' + (error && error.message ? error.message : String(error)));
    }
})()
""")

private fun unsubscribePushJs(workerUrl: String, done: (Boolean) -> Unit): Unit = js("""
(async () => {
    try {
        if (typeof navigator !== 'undefined' && navigator.serviceWorker) {
            const registration = await navigator.serviceWorker.getRegistration(workerUrl)
                || await navigator.serviceWorker.getRegistration();
            if (registration && registration.pushManager) {
                const subscription = await registration.pushManager.getSubscription();
                if (subscription) await subscription.unsubscribe();
            }
        }
        done(true);
    } catch (_) {
        done(false);
    }
})()
""")

private fun listenServiceWorkerJs(onPayload: (String) -> Unit): JsAny = js("""
(() => {
    if (typeof navigator === 'undefined' || !navigator.serviceWorker) return () => {};
    const listener = (event) => {
        const data = event && event.data;
        if (!data) return;
        if (data.duskPushMessage) {
            try { onPayload('message|' + JSON.stringify(data.duskPushMessage)); } catch (_) {}
        }
        if (data.duskPushClick !== undefined && data.duskPushClick !== null) {
            try { onPayload('click|' + String(data.duskPushClick)); } catch (_) {}
        }
    };
    navigator.serviceWorker.addEventListener('message', listener);
    return () => navigator.serviceWorker.removeEventListener('message', listener);
})()
""")

private fun removeServiceWorkerListenerJs(handle: JsAny): Unit = js("handle()")

internal actual fun attachPlatformPushHost(host: Any?) {}

internal actual suspend fun platformNotificationPermissionMode(): NotificationPermissionMode {
    if (!notificationExistsJs() || !secureContextJs()) return NotificationPermissionMode.UNAVAILABLE
    return if (notificationPermissionJs() == "granted") {
        NotificationPermissionMode.NOT_REQUIRED
    } else {
        NotificationPermissionMode.REQUIRED
    }
}

internal actual fun platformNotificationUnavailableReason(): String = "notification_unavailable"

/** 浏览器推送能力探测、服务工作线程注册与诊断描述。 */
public object BrowserPush {
    /** 浏览器是否具备安全上下文下的服务工作线程能力。 */
    public fun serviceWorkerSupported(): Boolean = try {
        secureContextJs() && serviceWorkerExistsJs()
    } catch (_: Throwable) {
        false
    }

    /** 注册站点根服务工作线程，返回作用域地址；不可用或失败时明确返回失败。 */
    public suspend fun registerServiceWorker(): Outcome<String> {
        if (!serviceWorkerSupported()) {
            return Outcome.Unsupported("push.service_worker", "service_worker_unavailable")
        }
        val encoded = suspendCancellableCoroutine<String> { continuation ->
            registerServiceWorkerJs { value ->
                if (continuation.isActive) continuation.resume(value)
            }
        }
        val separator = encoded.indexOf('|')
        if (separator <= 0) return Outcome.Failure(DuskFailure("服务工作线程注册失败", "service_worker_failed"))
        val ok = encoded.substring(0, separator) == "1"
        val value = encoded.substring(separator + 1)
        return if (ok && value.isNotBlank()) {
            Outcome.Value(value)
        } else {
            val code = if (value == "service_worker_unavailable") "service_worker_unavailable" else "service_worker_failed"
            Outcome.Failure(DuskFailure("服务工作线程注册失败", code))
        }
    }

    /** 实时读取浏览器通知权限，环境不支持时返回 unsupported。 */
    public fun notificationPermission(): String = try {
        notificationPermissionJs()
    } catch (_: Throwable) {
        "unsupported"
    }

    /** 输出能力诊断摘要，供证据日志核对安全上下文、服务工作线程与通知状态。 */
    public fun describe(): String {
        val secure = try {
            secureContextJs()
        } catch (_: Throwable) {
            false
        }
        return "sw=${serviceWorkerSupported()} secure=$secure notification=${notificationPermission()}"
    }
}

/**
 * 浏览器推送订阅适配器。
 * 注册时要求服务工作线程、后端地址与 VAPID 公钥齐备并订阅成功，否则记录并抛出明确失败；
 * 注销时移除页面消息监听、退订并清空令牌。
 */
public class BrowserPushAdapter(
    override val id: String,
    private val workerUrl: String = "/service-worker.js",
    private val backendUrl: String? = null,
    private val applicationServerKey: String? = null,
) : DuskPushChannelAdapter {
    private val tokenState = MutableStateFlow<String?>(null)
    private val messageFlow = MutableSharedFlow<DuskPushMessage>(extraBufferCapacity = 32)
    private val clickFlow = MutableSharedFlow<DuskPushMessage>(extraBufferCapacity = 32)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private var listenerHandle: JsAny? = null

    override val token: StateFlow<String?> = tokenState.asStateFlow()
    override val messages: SharedFlow<DuskPushMessage> = messageFlow.asSharedFlow()
    override val clicks: SharedFlow<DuskPushMessage> = clickFlow.asSharedFlow()

    /** 最近一次注册结果，失败或平台不支持均可直接核对。 */
    public var lastOutcome: Outcome<String>? = null
        private set

    override suspend fun register() {
        val configurationFailure = validateConfiguration()
        if (configurationFailure != null) {
            lastOutcome = configurationFailure
            tokenState.value = null
            throw IllegalStateException(outcomeMessage(configurationFailure))
        }
        val result = subscribeInternal()
        lastOutcome = result
        when (result) {
            is Outcome.Value -> {
                tokenState.value = result.value
                if (listenerHandle == null) {
                    listenerHandle = listenServiceWorkerJs(::handleWorkerPayload)
                }
            }
            is Outcome.Failure -> {
                tokenState.value = null
                throw IllegalStateException(result.failure.message)
            }
            is Outcome.Unsupported -> {
                tokenState.value = null
                throw IllegalStateException(result.reason)
            }
        }
    }

    override suspend fun unregister() {
        val handle = listenerHandle
        listenerHandle = null
        if (handle != null) {
            try {
                removeServiceWorkerListenerJs(handle)
            } catch (_: Throwable) {
                // 监听已失效时继续清理令牌。
            }
        }
        try {
            suspendCancellableCoroutine<Boolean> { continuation ->
                unsubscribePushJs(workerUrl) { success ->
                    if (continuation.isActive) continuation.resume(success)
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            // 退订失败仍清空本地令牌。
        } finally {
            tokenState.value = null
        }
    }

    private fun validateConfiguration(): Outcome<Nothing>? {
        if (!BrowserPush.serviceWorkerSupported()) {
            return Outcome.Unsupported("push.service_worker", "service_worker_unavailable")
        }
        if (backendUrl.isNullOrBlank()) {
            return Outcome.Failure(DuskFailure("未配置推送订阅后端", "push_backend_missing"))
        }
        if (applicationServerKey.isNullOrBlank()) {
            return Outcome.Failure(DuskFailure("缺少推送应用公钥", "push_vapid_missing"))
        }
        return null
    }

    private fun outcomeMessage(outcome: Outcome<Nothing>): String = when (outcome) {
        is Outcome.Failure -> outcome.failure.message
        is Outcome.Unsupported -> outcome.reason
        else -> "推送注册失败"
    }

    private suspend fun subscribeInternal(): Outcome<String> {
        val encoded = suspendCancellableCoroutine<String> { continuation ->
            subscribePushJs(
                workerUrl = workerUrl,
                applicationServerKey = applicationServerKey.orEmpty(),
                backendUrl = backendUrl.orEmpty(),
                channelId = id,
            ) { value ->
                if (continuation.isActive) continuation.resume(value)
            }
        }
        val separator = encoded.indexOf('|')
        if (separator <= 0) {
            return Outcome.Failure(DuskFailure("网页推送订阅失败", "push_subscribe_failed"))
        }
        val ok = encoded.substring(0, separator) == "1"
        val value = encoded.substring(separator + 1)
        if (ok && value.isNotBlank()) return Outcome.Value(value)
        val code = when {
            value == "service_worker_unavailable" || value == "push_api_unavailable" -> value
            value.startsWith("backend_status_") -> "push_backend_failed"
            else -> "push_subscribe_failed"
        }
        return Outcome.Failure(DuskFailure("网页推送订阅失败", code))
    }

    private fun handleWorkerPayload(encoded: String) {
        val separator = encoded.indexOf('|')
        if (separator <= 0) return
        val kind = encoded.substring(0, separator)
        val payload = encoded.substring(separator + 1)
        when (kind) {
            "message" -> {
                val parsed = try {
                    json.decodeFromString(DuskPushMessage.serializer(), payload)
                } catch (_: Exception) {
                    null
                } ?: return
                val normalized = if (parsed.channelId.isBlank()) parsed.copy(channelId = id) else parsed
                messageFlow.tryEmit(normalized)
            }
            "click" -> {
                if (payload.isNotBlank()) {
                    clickFlow.tryEmit(DuskPushMessage(channelId = id, clickUri = payload))
                }
            }
        }
    }
}
