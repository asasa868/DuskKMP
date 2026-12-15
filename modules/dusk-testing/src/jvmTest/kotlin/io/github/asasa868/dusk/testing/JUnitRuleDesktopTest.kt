/**
 * @projectName DuskKMP
 * @author Lzq
 * @date "Created by Lzq on 2026/12/15 15:12"
 * @version 0.1.0-alpha01
 * @description 桌面 JVM 验证 JUnit 规则逐例创建新容器并在结束后关闭。
 */
package io.github.asasa868.dusk.testing

import io.github.asasa868.dusk.core.plugin.PluginPlan
import io.github.asasa868.dusk.testing.harness.DuskJUnitRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.runner.Description
import org.junit.runners.model.Statement
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.JUnitCore

class DesktopRuleSample {
    @get:Rule val rule = DuskJUnitRule({ PluginPlan().apply { install(CounterPlugin, "desktop") } }, 5_000)
    @Test fun usesHarness() = runBlocking {
        assertEquals("desktop", rule.harness.runtime.service(CounterPlugin.key).id)
        rule.harness.keyValueStore.put("rule", "desktop")
        assertEquals("desktop", rule.harness.keyValueStore.get("rule"))
    }
}

class JUnitRuleDesktopTest {
    @Test fun ruleCreatesAndClosesHarnessPerTest() {
        val result = JUnitCore.runClasses(DesktopRuleSample::class.java)
        assertEquals(1, result.runCount)
        assertEquals(0, result.failureCount)
    }

    @Test fun ruleCleansUpOnFailure() {
        val rule = DuskJUnitRule({ PluginPlan() })
        val failure = AssertionError("用例失败")
        val statement = object : Statement() {
            override fun evaluate() { throw failure }
        }
        val result = runCatching { rule.apply(statement, Description.EMPTY).evaluate() }
        assertSame(failure, result.exceptionOrNull())
        assertTrue(rule.harness.scope.coroutineContext[Job]!!.isCompleted)
        assertTrue(runCatching { rule.harness.runtime }.isFailure)
    }
}
