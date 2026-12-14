/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 03:38"
 * @version 0.1.0-alpha01
 * @description 从真实选择器返回并核对组合内的实测事件。
 */
package io.github.asasa868.dusk.samples.android

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.*
import org.junit.Assert.assertTrue

class AndroidHostTest {
    @get:Rule val host = createAndroidComposeRule<JourneyActivity>()

    @Test fun hostAndCancel() {
        val packageName = host.activity.packageName
        host.waitUntil(35000) { "complete" in host.activity.records }
        val records = host.activity.records
        for (event in listOf("fallback", "theme rtl light callback", "privacy exposure dispose first=1")) {
            assertTrue(records.toString(), event in records)
        }
        host.onNodeWithText("选图取消").performClick()
        val device = InstrumentationRegistry.getInstrumentation().uiAutomation
        host.waitUntil(10000) { device.rootInActiveWindow?.packageName?.toString()?.let { it != packageName } == true }
        device.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        host.waitUntil(10000) { "cancel" in records }
        Assert.assertEquals(1, records.count { it == "cancel" })
    }
}
