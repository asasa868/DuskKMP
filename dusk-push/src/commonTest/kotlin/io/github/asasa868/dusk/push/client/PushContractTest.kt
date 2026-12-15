/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 12:00"
 * @version 0.1.0-alpha01
 * @description 核对推送客户端延迟注册、点击路由与通知权限契约。
 */
@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
package io.github.asasa868.dusk.push.client

import io.github.asasa868.dusk.core.Outcome
import io.github.asasa868.dusk.core.system.Permission
import io.github.asasa868.dusk.core.system.PermissionRequester
import io.github.asasa868.dusk.core.system.PermissionStatus
import io.github.asasa868.dusk.push.adapter.DuskPushChannelAdapter
import io.github.asasa868.dusk.push.event.DuskPushMessage
import io.github.asasa868.dusk.push.platform.NotificationPermissionMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

private class SpyAdapter(override val id: String) : DuskPushChannelAdapter {
    var registerCalls: Int = 0
    var unregisterCalls: Int = 0
    var tokenReads: Int = 0
    private val tokenState = MutableStateFlow<String?>("token-" + id)
    private val messageFlow = MutableSharedFlow<DuskPushMessage>(extraBufferCapacity = 8)
    private val clickFlow = MutableSharedFlow<DuskPushMessage>(extraBufferCapacity = 8)

    override val token: StateFlow<String?>
        get() {
            tokenReads++
            return tokenState
        }

    override val messages: SharedFlow<DuskPushMessage> = messageFlow

    override val clicks: SharedFlow<DuskPushMessage> = clickFlow

    override suspend fun register() {
        registerCalls++
        tokenState.value = "token-" + id
    }

    override suspend fun unregister() {
        unregisterCalls++
        tokenState.value = null
    }

    suspend fun sendMessage(message: DuskPushMessage) {
        messageFlow.emit(message)
    }

    suspend fun sendClick(message: DuskPushMessage) {
        clickFlow.emit(message)
    }
}

private class FakeRequester(
    private val status: PermissionStatus = PermissionStatus.GRANTED,
    private val fail: Boolean = false,
    private val cancel: Boolean = false,
) : PermissionRequester() {
    val requested = mutableListOf<Permission>()

    override suspend fun request(key: Permission): PermissionStatus {
        requested += key
        if (cancel) throw CancellationException("取消")
        if (fail) throw IllegalStateException("模拟权限请求失败")
        return status
    }
}

class PushContractTest {
    @Test fun activationZeroRegistration() = runTest {
        val routed = mutableListOf<String>()
        val client = DuskPushClient(
            scope = this,
            router = { uri ->
                routed += uri
                true
            },
            autoRouteClicks = true,
            permissionMode = { NotificationPermissionMode.NOT_REQUIRED },
        )
        val receivedMessages = mutableListOf<DuskPushMessage>()
        val receivedClicks = mutableListOf<DuskPushMessage>()
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        backgroundScope.launch(dispatcher, start = CoroutineStart.UNDISPATCHED) {
            client.messages.collect { receivedMessages += it }
        }
        backgroundScope.launch(dispatcher, start = CoroutineStart.UNDISPATCHED) {
            client.clicks.collect { receivedClicks += it }
        }
        val queued = SpyAdapter("queued")
        val direct = SpyAdapter("direct")
        var factoryCalls = 0
        client.enqueue("queued") {
            factoryCalls++
            queued
        }
        client.register(direct)

        assertFalse(client.active.value)
        assertEquals(0, factoryCalls)
        assertEquals(0, queued.registerCalls)
        assertEquals(0, queued.tokenReads)
        assertEquals(0, direct.registerCalls)
        assertEquals(0, direct.tokenReads)
        assertEquals(PushChannelStatus.PENDING, client.channels.value["queued"])
        assertEquals(PushChannelStatus.PENDING, client.channels.value["direct"])

        client.activate()
        runCurrent()

        assertTrue(client.active.value)
        assertEquals(1, factoryCalls)
        assertEquals(1, queued.registerCalls)
        assertEquals(1, direct.registerCalls)
        assertEquals(mapOf("queued" to "token-queued", "direct" to "token-direct"), client.tokens.value)
        assertEquals(PushChannelStatus.REGISTERED, client.channels.value["queued"])
        assertEquals(PushChannelStatus.REGISTERED, client.channels.value["direct"])

        val message = DuskPushMessage("queued", title = "标题", body = "正文", data = mapOf("k" to "v"))
        queued.sendMessage(message)
        runCurrent()
        assertEquals(listOf(message), receivedMessages)

        val click = DuskPushMessage("queued", clickUri = "dusk://push/1")
        queued.sendClick(click)
        runCurrent()
        assertEquals(listOf(click), receivedClicks)
        assertEquals(listOf("dusk://push/1"), routed)

        val duplicate = SpyAdapter("direct")
        client.register(duplicate)
        runCurrent()
        assertEquals(0, duplicate.registerCalls)
        assertEquals(0, duplicate.tokenReads)
        assertEquals("token-direct", client.tokens.value["direct"])

        client.unregister("queued")
        assertEquals(1, queued.unregisterCalls)
        assertFalse(client.tokens.value.containsKey("queued"))
        assertEquals(PushChannelStatus.UNREGISTERED, client.channels.value["queued"])

        val lateMessage = DuskPushMessage("queued", title = "注销后")
        queued.sendMessage(lateMessage)
        val lateClick = DuskPushMessage("queued", clickUri = "dusk://push/after")
        queued.sendClick(lateClick)
        runCurrent()
        assertFalse(receivedMessages.contains(lateMessage))
        assertFalse(receivedClicks.contains(lateClick))
        assertFalse(routed.contains("dusk://push/after"))

        client.deactivate()
    }

    @Test fun clicksAndRouting() = runTest {
        val events = mutableListOf<String>()
        val client = DuskPushClient(
            scope = this,
            router = { uri ->
                events += "route:" + uri
                true
            },
            autoRouteClicks = true,
            permissionMode = { NotificationPermissionMode.NOT_REQUIRED },
        )
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        backgroundScope.launch(dispatcher, start = CoroutineStart.UNDISPATCHED) {
            client.clicks.collect { events += "click:" + it.clickUri }
        }
        val adapter = SpyAdapter("auto")
        client.register(adapter)
        client.activate()
        runCurrent()

        val first = DuskPushMessage("auto", clickUri = "dusk://one")
        adapter.sendClick(first)
        runCurrent()
        assertEquals(listOf("click:dusk://one", "route:dusk://one"), events)

        val empty = DuskPushMessage("auto", clickUri = null)
        adapter.sendClick(empty)
        runCurrent()
        assertEquals(2, events.count { it.startsWith("click:") })
        assertEquals(1, events.count { it.startsWith("route:") })

        adapter.sendClick(first)
        runCurrent()
        assertEquals(3, events.count { it.startsWith("click:") })
        assertEquals(2, events.count { it == "route:dusk://one" })

        val manualRoutes = mutableListOf<String>()
        val manualClient = DuskPushClient(
            scope = this,
            router = { uri ->
                manualRoutes += uri
                true
            },
            autoRouteClicks = false,
            permissionMode = { NotificationPermissionMode.NOT_REQUIRED },
        )
        val manualClicks = mutableListOf<DuskPushMessage>()
        backgroundScope.launch(dispatcher, start = CoroutineStart.UNDISPATCHED) {
            manualClient.clicks.collect { manualClicks += it }
        }
        val manualAdapter = SpyAdapter("manual")
        manualClient.register(manualAdapter)
        manualClient.activate()
        runCurrent()

        val offClick = DuskPushMessage("manual", clickUri = "dusk://off")
        manualAdapter.sendClick(offClick)
        runCurrent()
        assertEquals(listOf(offClick), manualClicks)
        assertTrue(manualRoutes.isEmpty())
        assertTrue(manualClient.handleClickUri("dusk://manual"))
        assertEquals(listOf("dusk://manual"), manualRoutes)

        val throwing = DuskPushClient(
            scope = this,
            router = { error("路由异常") },
            autoRouteClicks = true,
            permissionMode = { NotificationPermissionMode.NOT_REQUIRED },
        )
        assertFalse(throwing.handleClickUri("dusk://bad"))
        assertFalse(throwing.handleClickUri("   "))

        manualClient.deactivate()
        client.deactivate()
    }

    @Test fun permissionModel() = runTest {
        val modeClient: (NotificationPermissionMode) -> DuskPushClient = { mode ->
            DuskPushClient(scope = this, permissionMode = { mode })
        }
        val requester = FakeRequester(PermissionStatus.GRANTED)

        assertEquals(
            Outcome.Value(PermissionStatus.GRANTED),
            modeClient(NotificationPermissionMode.NOT_REQUIRED).requestNotificationPermission(requester),
        )
        assertTrue(requester.requested.isEmpty())

        assertEquals(
            Outcome.Value(PermissionStatus.DENIED),
            modeClient(NotificationPermissionMode.DISABLED).requestNotificationPermission(requester),
        )
        assertTrue(requester.requested.isEmpty())

        assertEquals(
            Outcome.Value(PermissionStatus.GRANTED),
            modeClient(NotificationPermissionMode.REQUIRED).requestNotificationPermission(requester),
        )
        assertEquals(listOf(Permission.NOTIFICATIONS), requester.requested)

        assertEquals(
            Outcome.Value(PermissionStatus.DENIED),
            modeClient(NotificationPermissionMode.REQUIRED)
                .requestNotificationPermission(FakeRequester(PermissionStatus.DENIED)),
        )
        assertEquals(
            Outcome.Value(PermissionStatus.UNKNOWN),
            modeClient(NotificationPermissionMode.REQUIRED)
                .requestNotificationPermission(FakeRequester(PermissionStatus.UNKNOWN)),
        )

        val unavailable = modeClient(NotificationPermissionMode.UNAVAILABLE)
            .requestNotificationPermission(requester)
        assertIs<Outcome.Unsupported>(unavailable)
        assertEquals("push.notification", unavailable.capability)

        val failed = modeClient(NotificationPermissionMode.REQUIRED)
            .requestNotificationPermission(FakeRequester(fail = true))
        assertIs<Outcome.Failure>(failed)
        assertEquals("notification_permission_failed", failed.failure.code)

        assertFailsWith<CancellationException> {
            modeClient(NotificationPermissionMode.REQUIRED)
                .requestNotificationPermission(FakeRequester(cancel = true))
        }

        assertEquals(
            NotificationPermissionMode.REQUIRED,
            modeClient(NotificationPermissionMode.REQUIRED).notificationPermissionMode(),
        )
    }

    @Test fun invalidAndReplacedQueueIds() = runTest {
        val client = DuskPushClient(scope = this, permissionMode = { NotificationPermissionMode.NOT_REQUIRED })
        assertFailsWith<IllegalArgumentException> { client.enqueue("   ") { SpyAdapter("bad") } }
        assertFailsWith<IllegalArgumentException> { client.register(SpyAdapter(" ")) }

        val first = SpyAdapter("same")
        val second = SpyAdapter("same")
        var firstCalls = 0
        var secondCalls = 0
        client.enqueue("same") {
            firstCalls++
            first
        }
        client.enqueue("same") {
            secondCalls++
            second
        }
        client.activate()
        runCurrent()
        assertEquals(0, firstCalls)
        assertEquals(1, secondCalls)
        assertEquals(1, second.registerCalls)
        assertEquals(0, first.registerCalls)
        assertEquals(PushChannelStatus.REGISTERED, client.channels.value["same"])

        val pending = SpyAdapter("pending")
        val other = DuskPushClient(scope = this, permissionMode = { NotificationPermissionMode.NOT_REQUIRED })
        other.register(pending)
        other.unregister("pending")
        other.activate()
        runCurrent()
        assertFalse(other.channels.value.containsKey("pending"))
        assertNull(other.tokens.value["pending"])
        assertEquals(0, pending.registerCalls)
        assertEquals(0, pending.tokenReads)

        client.deactivate()
        other.deactivate()
    }
}
