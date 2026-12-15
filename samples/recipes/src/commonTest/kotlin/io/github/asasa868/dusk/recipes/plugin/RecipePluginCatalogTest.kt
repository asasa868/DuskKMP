/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 验证延迟创建、失败回滚与注入渠道约束。
 */
package io.github.asasa868.dusk.recipes.plugin

import io.github.asasa868.dusk.core.plugin.*
import io.github.asasa868.dusk.recipes.di.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class RecipePluginCatalogTest {
    @Test fun delayedPluginsAreRegisteredExplicitly() = runTest {
        var created = 0
        val plan = PluginPlan()
        val catalog = RecipeCatalog(
            { created++; RecipeService { null } },
            { created++; RecipeService { it.isNotBlank() } },
            { created++; RecipeService { PaymentResult.PENDING } },
        )
        catalog.register(plan)
        val host = DuskHost(ProcessRole.MAIN)
        try {
            host.initialize(plan = plan.fork())
            assertEquals(0, created)
            assertFails { host.service(RecipeCatalog.payment.key) }
            assertTrue(host.activateDeferred().success)
            assertEquals(3, created)
            assertNull(host.service(RecipeCatalog.location.key).invoke(Unit))
            assertTrue(host.service(RecipeCatalog.share.key).invoke("文章"))
            assertEquals(PaymentResult.PENDING, host.service(RecipeCatalog.payment.key).invoke("订单"))
            assertFails { catalog.register(plan) }
        } finally { host.close() }
    }

    @Test fun simulatedCrashChannelsAreExplicit() {
        for (channel in SimulatedCrashAdapter.Channel.entries) {
            val adapter = SimulatedCrashAdapter(channel)
            adapter.report(IllegalStateException("已脱敏"))
            assertEquals(listOf("模拟 " + channel.name + " 已脱敏"), adapter.records)
        }
    }

    @Test fun rejectsEmptyAndDuplicateChannels() {
        fun sink() = object : AnalyticsSink {
            override val name = "宿主"
            override fun track(event: String) = Unit
        }
        assertFails { AnalyticsRegistry(emptySet()) }
        assertFails { AnalyticsRegistry(setOf(sink(), sink())) }
        assertFails { AnalyticsRegistry(setOf(sink())).track(" ") }
    }
}
