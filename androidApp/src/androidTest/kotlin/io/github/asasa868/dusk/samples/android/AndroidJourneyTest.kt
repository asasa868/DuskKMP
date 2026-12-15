package io.github.asasa868.dusk.samples.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 使用真实活动和网络；检查点由构建机记录层级与截图，并控制夹具启停。 */
@RunWith(AndroidJUnit4::class)
class AndroidJourneyTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val evidence get() = File(instrumentation.targetContext.filesDir,
        InstrumentationRegistry.getArguments().getString("checkpointRun") ?: "q010-android").apply { mkdirs() }

    private fun awaitState(label: String) {
        val text = "当前状态：$label"
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    private fun metrics(): JSONObject {
        // 模拟器网关可能提前关闭短连接。只重试未收齐的只读响应。
        repeat(3) {
            readMetrics()?.let { return it }
        }
        error("夹具指标响应不完整")
    }

    private fun readMetrics(): JSONObject? {
        // 独立短连接探针，避免系统 HttpURLConnection 复用跨检查点的过期连接。
        return Socket().use { socket ->
            socket.connect(InetSocketAddress(if (android.os.Build.FINGERPRINT.contains("generic") || android.os.Build.MODEL.contains("sdk")) "10.0.2.2" else "127.0.0.1", 18891), 2_000)
            socket.soTimeout = 2_000
            socket.getOutputStream().write("GET /metrics HTTP/1.1\r\nHost: 10.0.2.2\r\nConnection: keep-alive\r\n\r\n".toByteArray())
            socket.getOutputStream().flush()
            val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
            val status = reader.readLine() ?: return null
            check(status.startsWith("HTTP/1.1 200")) { "夹具指标响应失败：$status" }
            var length = -1
            while (true) {
                val header = reader.readLine() ?: return null
                if (header.isEmpty()) break
                if (header.startsWith("Content-Length:", ignoreCase = true)) {
                    length = header.substringAfter(':').trim().toInt()
                }
            }
            check(length in 1..4096) { "夹具指标长度异常 $length" }
            val body = CharArray(length)
            var offset = 0
            while (offset < length) {
                val count = reader.read(body, offset, length - offset)
                if (count < 0) return null
                offset += count
            }
            JSONObject(String(body))
        }
    }

    private fun awaitMetric(predicate: (JSONObject) -> Boolean): JSONObject {
        val deadline = System.nanoTime() + 10_000_000_000L
        while (true) {
            val value = metrics()
            if (predicate(value)) return value
            check(System.nanoTime() < deadline) { "夹具计数未达到预期：$value" }
            Thread.sleep(30)
        }
    }

    private fun checkpoint(name: String, expected: String, control: String = "capture", closed: Boolean = false) {
        if (!closed) File(evidence, "$name-semantics.txt").writeText(compose.onRoot().printToString())
        val phase = JSONObject().put("name", name).put("expected", expected).put("control", control).put("closed", closed)
        File(evidence, "phase.json").writeText(phase.toString())
        val ack = File(evidence, "$name.ack")
        val deadline = System.nanoTime() + 60_000_000_000L
        while (!ack.exists()) {
            check(System.nanoTime() < deadline) { "构建机未确认检查点：$name" }
            Thread.sleep(100)
        }
    }

    @Test
    fun realControlsRecoverCancelAndReleaseHost() {
        awaitState("初始")
        checkpoint("initial", "当前状态：初始")
        compose.onNodeWithText("加载成功").performClick()
        awaitState("成功")
        compose.onNodeWithText("林远").assertIsDisplayed()
        checkpoint("success", "当前状态：成功")
        compose.onNodeWithText("请求失败").performClick()
        awaitState("失败")
        compose.onNodeWithText("服务器返回异常状态").assertIsDisplayed()
        checkpoint("failure", "当前状态：失败")
        compose.onNodeWithText("重试").performClick()
        awaitState("成功")
        checkpoint("retry", "当前状态：成功")
        val cancelledBefore = metrics().getInt("cancelled")
        compose.onNodeWithText("慢请求").performClick()
        awaitState("加载中")
        awaitMetric { it.getInt("active") == 1 }
        compose.onNodeWithText("取消").performClick()
        awaitState("已取消")
        awaitMetric { it.getInt("active") == 0 && it.getInt("cancelled") == cancelledBefore + 1 }
        checkpoint("cancelled", "当前状态：已取消")
        checkpoint("stop-service", "当前状态：已取消", control = "stop")
        compose.onNodeWithText("加载成功").performClick()
        awaitState("失败")
        // 构建机网关可能立即拒绝连接。由夹具预先指定预期类别，禁止从界面倒推。
        val expected = when (InstrumentationRegistry.getArguments().getString("disconnectCategory", "TIMEOUT")) {
            "TIMEOUT" -> "连接超时"
            "TRANSPORT" -> "网络连接失败"
            else -> error("未识别的断网模式")
        }
        compose.onNodeWithText(expected).assertIsDisplayed()
        checkpoint("disconnected", "当前状态：失败")
        checkpoint("start-service", "当前状态：失败", control = "start")
        compose.onNodeWithText("重试").performClick()
        awaitState("成功")
        checkpoint("reconnected", "当前状态：成功")
        val beforeClose = metrics()
        compose.onNodeWithText("慢请求").performClick()
        awaitState("加载中")
        awaitMetric { it.getInt("active") == 1 }
        compose.activityRule.scenario.close()
        instrumentation.waitForIdleSync()
        val released = awaitMetric { it.getInt("active") == 0 && it.getInt("connections") == 0 && it.getInt("cancelled") == beforeClose.getInt("cancelled") + 1 }
        Thread.sleep(1_500)
        val after = metrics()
        assertEquals(released.getInt("completed"), after.getInt("completed"))
        assertEquals(0, after.getInt("active"))
        assertEquals(0, after.getInt("connections"))
        assertTrue(compose.activityRule.scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED)
        File(evidence, "host-release.json").writeText(JSONObject().put("beforeClose", beforeClose).put("released", released).put("after", after).toString())
        checkpoint("host-closed", "", closed = true)
    }
}
