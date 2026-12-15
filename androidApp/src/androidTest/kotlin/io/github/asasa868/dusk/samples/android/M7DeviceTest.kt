/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 13:00"
 * @version 0.1.0-alpha01
 * @description 设备验收网页桥、渲染进程重建、H5 回传以及推送权限与本地通知通道。
 */
package io.github.asasa868.dusk.samples.android

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.platform.app.InstrumentationRegistry
import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.system.Permission
import io.github.asasa868.dusk.core.system.PermissionRequester
import io.github.asasa868.dusk.core.system.PermissionStatus
import io.github.asasa868.dusk.push.DuskPush
import io.github.asasa868.dusk.push.event.DuskPushMessage
import io.github.asasa868.dusk.push.platform.AndroidPushHost
import io.github.asasa868.dusk.push.platform.AndroidVendorPushAdapter
import io.github.asasa868.dusk.push.platform.NotificationPermissionMode
import io.github.asasa868.dusk.samples.compose.m7HostJourney
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Test

class M7DeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private fun log(text: String) = Log.i("DuskM7", text)

    private fun fixtureLog(reset: Boolean = false): String {
        val url = "http://10.0.2.2:18891/fixture/web/log" + if (reset) "?reset=1" else ""
        val connection = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 4000; readTimeout = 4000
        }
        return try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun waitUntil(timeoutMillis: Long, condition: () -> Boolean): Boolean {
        val result = withTimeoutOrNull(timeoutMillis) {
            while (!condition()) delay(50)
            true
        }
        return result == true
    }

    private fun findWebView(root: View): WebView? {
        if (root is WebView) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                findWebView(root.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    @Test fun pushDeferredClickAndH5(): Unit = runBlocking {
        m7HostJourney({ line -> log(line) })
        val clickHost = AndroidPushHost(app)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("dusk://push/android")).setClass(app, MainActivity::class.java)
        val handled = clickHost.handleClickIntent(intent)
        check(handled) { "真实点击意图未路由" }
        log("device clickIntent=$handled")
        M7H5Activity.reset()
        val activity = instrumentation.startActivitySync(
            Intent(app, M7H5Activity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        try {
            check(waitUntil(12000) { M7H5Activity.done }) { "H5 宿主桥未完成" }
        } finally {
            activity.finish()
        }
        log("device h5=true")
    }

    @Test fun webViewSecurityAndCrash(): Unit = runBlocking {
        check(fixtureLog(reset = true).isNotEmpty())
        M7WebActivity.reset()
        val activity = instrumentation.startActivitySync(
            Intent(app, M7WebActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("url", "http://10.0.2.2:18891/fixture/web/view"),
        )
        try {
            check(waitUntil(20000) { M7WebActivity.events.count { it == "finished" } >= 1 }) {
                "主页面未加载完成 " + M7WebActivity.events
            }
            var fixture = ""
            check(waitUntil(12000) {
                fixture = fixtureLog()
                fixture.contains("main-received-ack") && M7WebActivity.received.contains("main")
            }) { "桥或子框隔离未生效 " + fixture + " received=" + M7WebActivity.received + " events=" + M7WebActivity.events }
            check(fixture.contains("main-loaded") && fixture.contains("main-bridge=true") &&
                fixture.contains("frame-loaded") && !M7WebActivity.received.contains("iframe")) { fixture + " " + M7WebActivity.received }
            log("device web untrustedFrameRejected=true bridgeAck=true received=" + M7WebActivity.received.joinToString(","))
            var first: WebView? = null
            instrumentation.runOnMainSync { first = findWebView(activity.window.decorView) }
            val initial = checkNotNull(first) { "首页没有 WebView" }
            check(fixtureLog(reset = true).isNotEmpty())
            M7WebActivity.reset()
            instrumentation.runOnMainSync { initial.loadUrl("chrome://crash") }
            check(waitUntil(20000) {
                M7WebActivity.events.contains("crash") && M7WebActivity.events.count { it == "started" } >= 1 &&
                    M7WebActivity.events.count { it == "finished" } >= 1
            }) { "渲染进程退出后未重建 " + M7WebActivity.events }
            var second: WebView? = null
            instrumentation.runOnMainSync { second = findWebView(activity.window.decorView) }
            assertNotNull(second)
            assertNotSame(initial, second)
            check(waitUntil(12000) {
                val log = fixtureLog()
                log.contains("main-loaded") && log.contains("main-bridge=true") && log.contains("main-received-ack")
            }) { "重建后页面未重新加载 " + fixtureLog() }
            check(!M7WebActivity.received.contains("iframe")) { M7WebActivity.received.toString() }
            log("device web crashRebuilt=true events=" + M7WebActivity.events.distinct().joinToString(","))
        } finally {
            activity.finish()
        }
    }

    @Test fun notificationPermissionAndRealHost(): Unit = runBlocking {
        val client = DuskPush.client()
        val requester = object : PermissionRequester() {
            var calls: Int = 0
            var asked: Permission? = null
            override suspend fun request(key: Permission): PermissionStatus {
                calls++; asked = key
                return PermissionStatus.GRANTED
            }
        }
        val mode = client.notificationPermissionMode()
        val outcome = client.requestNotificationPermission(requester)
        val expectedGrants = if (Build.VERSION.SDK_INT >= 33) 1 else 0
        if (Build.VERSION.SDK_INT >= 33) check(mode == NotificationPermissionMode.REQUIRED)
        else check(mode == NotificationPermissionMode.NOT_REQUIRED || mode == NotificationPermissionMode.DISABLED)
        check(requester.calls == expectedGrants) { "权限请求次数不符 $mode ${requester.calls}" }
        if (Build.VERSION.SDK_INT >= 33) check(requester.asked == Permission.NOTIFICATIONS)
        if (mode != NotificationPermissionMode.DISABLED) check(outcome == Outcome.Value(PermissionStatus.GRANTED))
        else check(outcome == Outcome.Value(PermissionStatus.DENIED))
        log("device permission api=${Build.VERSION.SDK_INT} mode=$mode calls=${requester.calls} outcome=$outcome")
        val host = AndroidPushHost(app)
        check(host.ensureChannel() is Outcome.Value)
        val message = DuskPushMessage(
            "vendor-real", title = "M7 安卓推送", body = "本地通知", clickUri = "dusk://push/android",
        )
        if (Build.VERSION.SDK_INT >= 33) {
            val ui = instrumentation.uiAutomation
            ui.revokeRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
            val denied = host.showNotification(message, MainActivity::class.java)
            check(denied is Outcome.Failure && denied.failure.code == "notification_unavailable") { denied.toString() }
            log("device notification denied=$denied")
            ui.grantRuntimePermission(app.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        }
        val adapter = AndroidVendorPushAdapter(app, "vendor-real", MainActivity::class.java)
        try {
            adapter.register()
            val token = adapter.token.value
            val delivered = adapter.deliver(message)
            if (Build.VERSION.SDK_INT >= 33 || mode == NotificationPermissionMode.NOT_REQUIRED) {
                check(delivered is Outcome.Value) { delivered.toString() }
            }
            log("device real android token=$token deliver=$delivered")
        } finally {
            adapter.unregister()
        }
        check(adapter.token.value == null)
    }

}

