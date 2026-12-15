/**
 * @projectName DuskKMP
 * @author Lzq
 * @date 2026/12/15
 * @version 0.1.0-alpha02
 * @description 校验宿主集合注入与延迟工厂失败补偿。
 */
package io.github.asasa868.dusk.recipes.plugin

import io.github.asasa868.dusk.core.di.DuskDI
import io.github.asasa868.dusk.core.plugin.*
import io.github.asasa868.dusk.recipes.di.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class RecipeHostFailureTest {
    @Test fun explicitInjection() {
        val events = mutableListOf<String>()
        val di = DuskDI()
        HostAnalytics.install(di, setOf(object : AnalyticsSink {
            override val name = "宿主"
            override fun track(event: String) { events.add(event) }
        }))
        di.find(HostAnalytics.registry).track("首页")
        assertEquals(listOf("首页"), events)
    }

    @Test fun brokenDelayedRecipeReturnsFailureCode() = runTest {
        var closed = false
        val plan = PluginPlan()
        RecipeCatalog({ RecipeService({ closed = true }) { null } }, { error("模拟分享失败") },
            { RecipeService { PaymentResult.FAILED } }).register(plan)
        val host = DuskHost(ProcessRole.MAIN)
        try {
            host.initialize(plan = plan)
            assertEquals("activation_failed", host.activateDeferred().errorCode)
            assertTrue(closed)
        } finally { host.close() }
    }
}
